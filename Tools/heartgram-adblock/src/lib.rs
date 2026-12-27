//! Network filtering and declarative, site-specific CSS for the Android browser.
//! No Java pointers, page scripting engine or network access in this library.
use adblock::{Engine, FilterSet, lists::ParseOptions, request::Request};
use jni::{
    JNIEnv,
    objects::{JClass, JObjectArray, JString},
    sys::{jboolean, jint, jstring},
};
use std::io::Read;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::{Arc, RwLock};

const MAX_LIST_BYTES: usize = 8 * 1024 * 1024;
const MAX_TOTAL_BYTES: usize = 24 * 1024 * 1024;
const MAX_CSS_BYTES: usize = 96 * 1024;

// New lists compile off-lock on HeartGram's worker. Readers only clone an Arc,
// so a slow request can finish on the previous engine during a refresh.
static ACTIVE: RwLock<Option<Arc<Engine>>> = RwLock::new(None);

fn current() -> Option<Arc<Engine>> {
    ACTIVE.read().ok()?.clone()
}

fn publish(engine: Option<Engine>) -> bool {
    let next = engine.map(Arc::new);
    let Ok(mut guard) = ACTIVE.write() else {
        return false;
    };
    let previous = std::mem::replace(&mut *guard, next);
    drop(guard);
    drop(previous);
    true
}

// Unsupported uBO conditional blocks must never become unconditional filters.
// Interpret only unambiguous platform predicates. Keep unknown branches inert.
fn supported_lines(input: String) -> String {
    if !input.contains("!#if") {
        return input;
    }
    let mut out = String::with_capacity(input.len());
    let mut stack = Vec::new();
    let mut active = true;
    for line in input.lines() {
        let l = line.trim();
        if let Some(condition) = l.strip_prefix("!#if ") {
            let yes = match condition.trim() {
                "env_mobile" | "env_chromium" => Some(true),
                "!env_mobile" | "!env_chromium" | "env_firefox" => Some(false),
                "!env_firefox" => Some(true),
                _ => None,
            };
            stack.push((active, yes));
            active = active && yes == Some(true);
        } else if l == "!#else" {
            active = matches!(stack.last(), Some((true, Some(false))));
        } else if l == "!#endif" {
            active = stack.pop().map(|(outer, _)| outer).unwrap_or(false);
        } else if active {
            out.push_str(line);
            out.push('\n');
        }
    }
    out
}

fn build(paths: &[String], starter: &str) -> Option<Engine> {
    let mut filters = FilterSet::new(false);
    filters.add_filter_list(starter.to_owned(), ParseOptions::default());
    let mut remaining = MAX_TOTAL_BYTES;
    for path in paths {
        let limit = MAX_LIST_BYTES.min(remaining);
        let mut text = String::new();
        std::fs::File::open(path)
            .ok()?
            .take((limit + 1) as u64)
            .read_to_string(&mut text)
            .ok()?;
        if text.is_empty() || text.len() > limit {
            return None;
        }
        remaining -= text.len();
        filters.add_filter_list(supported_lines(text), ParseOptions::default());
    }
    Some(Engine::new_with_filter_set(filters))
}

fn decision(engine: &Engine, url: &str, source: &str, kind: &str, method: &str) -> jint {
    let Ok(req) = Request::new(url, source, kind, method) else {
        return 0;
    };
    let result = engine.check_network_request(&req);
    if !result.should_block() {
        0
    } else if result.important {
        2
    } else {
        1
    }
}

fn selectors(engine: &Engine, url: &str) -> String {
    let resources = engine.url_cosmetic_resources(url);
    let mut out = String::new();
    for s in resources.hide_selectors {
        if s.len() > 1024
            || s.contains(['{', '}', '\n', '\r', '\0', '@', ';', '\\'])
            || s.contains("/*")
        {
            continue;
        }
        if out.len() + s.len() + 1 > MAX_CSS_BYTES {
            break;
        }
        out.push_str(&s);
        out.push('\n');
    }
    out
}

fn text(env: &mut JNIEnv, input: &JString) -> Option<String> {
    Some(env.get_string(input).ok()?.into())
}

// A malformed list or a failed JNI conversion must not unwind into Android.
fn guarded<T: Default>(f: impl FnOnce() -> Option<T>) -> T {
    catch_unwind(AssertUnwindSafe(f))
        .ok()
        .flatten()
        .unwrap_or_default()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_exteragram_messenger_adblock_interop_BraveEngine_nativeInstall(
    mut env: JNIEnv,
    _: JClass,
    paths: JObjectArray,
    starter: JString,
) -> jboolean {
    guarded(|| {
        let count = env.get_array_length(&paths).ok()?;
        if count > 32 {
            return None;
        }
        let mut files = Vec::new();
        for index in 0..count {
            let path: JString = env.get_object_array_element(&paths, index).ok()?.into();
            files.push(text(&mut env, &path)?);
            env.delete_local_ref(path).ok()?;
        }
        let engine = build(&files, &text(&mut env, &starter)?)?;
        Some(publish(Some(engine)) as jboolean)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_exteragram_messenger_adblock_interop_BraveEngine_nativeClear(
    _: JNIEnv,
    _: JClass,
) {
    guarded(|| Some(publish(None)));
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_exteragram_messenger_adblock_interop_BraveEngine_nativeCheck(
    mut env: JNIEnv,
    _: JClass,
    url: JString,
    source: JString,
    kind: JString,
    method: JString,
) -> jint {
    guarded(|| {
        let engine = current()?;
        Some(decision(
            &engine,
            &text(&mut env, &url)?,
            &text(&mut env, &source)?,
            &text(&mut env, &kind)?,
            &text(&mut env, &method)?,
        ))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_exteragram_messenger_adblock_interop_BraveEngine_nativeSelectors(
    mut env: JNIEnv,
    _: JClass,
    url: JString,
) -> jstring {
    guarded(|| {
        let engine = current()?;
        let css = selectors(&engine, &text(&mut env, &url)?);
        if css.is_empty() {
            return None;
        }
        Some(env.new_string(css).ok()?.into_raw())
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    const PAGE: &str = "https://news.example.org/article";

    #[test]
    fn applies_exceptions_types_wildcards_and_methods() {
        let e = build(&[], "||cdn.example.net/assets/*-ads.js$third-party,script\n@@||cdn.example.net/assets/safe-ads.js$script\n||cdn.example.net/assets/a-ads.js$script,important\n||track.example.net^$domain=example.org,xmlhttprequest").unwrap();
        let check = |file: &str, kind: &str| {
            decision(
                &e,
                &format!("https://cdn.example.net/assets/{file}"),
                PAGE,
                kind,
                "GET",
            )
        };
        assert_eq!(check("releases.js", "script"), 0);
        assert_eq!(check("sale-ads.js", "script"), 1);
        assert_eq!(check("sale-ads.js", "image"), 0);
        assert_eq!(check("safe-ads.js", "script"), 0);
        assert_eq!(check("a-ads.js", "script"), 2);
        assert_eq!(
            decision(&e, "https://track.example.net/a", PAGE, "xhr", "GET"),
            1
        );
        assert_eq!(decision(&e, "malformed", PAGE, "xhr", "GET"), 0);
    }

    #[test]
    fn conditional_rules_and_declarative_css_only() {
        let filtered = supported_lines("!#if ext_ublock\n||a.test^\n!#else\n||b.test^\n!#endif\n!#if env_mobile\nexample.org##.adbox\n!#if env_firefox\n||c.test^\n!#endif\n!#endif\nexample.org##+js(no-fetch-if,ads)\nexample.org##.keep\nnews.example.org#@#.keep\n".to_owned());
        assert!(!filtered.contains("||"));
        let e = build(&[], &filtered).unwrap();
        assert_eq!(selectors(&e, PAGE), ".adbox\n");
        assert!(selectors(&e, "https://other.example.net").is_empty());
    }

    #[test]
    fn refresh_retains_in_flight_reader() {
        assert!(publish(build(&[], "||blocked.test^")));
        let reader = current().unwrap();
        assert!(build(&["missing-file".into()], "").is_none());
        assert!(publish(build(&[], "||other.test^")));
        assert_eq!(
            decision(&reader, "https://blocked.test/a", PAGE, "image", "GET"),
            1
        );
        assert_eq!(
            decision(
                &current().unwrap(),
                "https://blocked.test/a",
                PAGE,
                "image",
                "GET"
            ),
            0
        );
        assert!(publish(None));
        assert!(current().is_none());
    }
}
