"""Both settings wire formats share exact validation; hostile input cannot select a private store."""
import os
import shutil
import subprocess
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "TMessagesProj/src/main/java"


def span(source, first, last):
    start = source.index(first)
    return source[start:source.index(last, start)]


def test_portable_preference_wire_formats(tmp_path):
    jbr = ROOT.parent / "verify-tools/jbr/bin"
    compiler = os.environ.get("JAVAC") or (jbr / "javac" if (jbr / "javac").exists() else shutil.which("javac"))
    runtime = os.environ.get("JAVA") or (jbr / "java" if (jbr / "java").exists() else shutil.which("java"))
    jars = list((ROOT.parent / "verify-tools").glob("gradle/gradle-*/lib/gson-*.jar"))
    if not jars:
        cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1/com.google.code.gson/gson"
        jars = sorted(cache.glob("*/*/gson-*.jar"), reverse=True)
    if compiler is None or runtime is None or not jars:
        pytest.skip("JDK and existing local Gson jar are required")

    neko = (JAVA/"tw/nekomimi/nekogram/helpers/SettingsBackupHelper.java").read_text()
    etg = (JAVA/"app/exteraless/backup/EtgBackup.java").read_text()
    neko_export = span(neko, "        var portable = ", '        spToJSON("aiConfig"')
    neko_sections = span(neko, "    private static final java.util.Set<String> IMPORTABLE_SECTIONS", "    private static void spToJSON")
    neko_gate = span(neko, "            if (!IMPORTABLE_SECTIONS.contains(spName)", "            SharedPreferences preferences")
    neko_import = span(neko, "        int portableRestored =", "        reloadAllConfigs();")
    api_helpers = span(neko, "    private static boolean validCustomApi(", "    public static void importSettings(")
    api_export = span(neko, "        if (!isCloud && includeApiKeys)", "        var portable = ")
    assert 'backupSettingsJson(isCloud, indentSpaces, false)' in neko
    assert 'ExportSettingsIncludeApiKeys), "", false, false)' in neko
    assert 'checkBoxCell.setChecked(true' not in neko
    assert 'importCustomApi(element.getValue().getAsJsonObject(), editor);' in neko
    etg_codec = span(etg, "    private static void exportHeartGram(", "    // ---- Чтение файла")
    etg_count = span(etg, "        count += PortablePreferences.decode(", "        return count;")
    assert '"rounddual_available"' not in etg
    assert 'mainconfig.add("rounddual_available")' not in neko
    for key in ("audio_recorder_noise_suppression", "header_done_button_style", "header_done_button_shape",
                "round_video_frame_rate", "round_video_composition", "round_video_video_bitrate"):
        assert f'mainconfig.add("{key}")' in neko
    assert 'if ("mainconfig".equals(spName) && ("rounddual_available".equals(key)' in neko

    src = {
        "android.content.SharedPreferences": """public interface SharedPreferences {
            java.util.Map<String,?> getAll(); Editor edit();
            interface Editor {
                Editor putBoolean(String key,boolean v); Editor putInt(String key,int v);
                Editor putString(String key,String v); boolean commit();
            }
        }""",
        "app.heartgram.HeartGramPrefs": """public class HeartGramPrefs {
            public static android.content.SharedPreferences current;
            public static android.content.SharedPreferences prefs(){ return current; }
        }""",
        "app.heartgram.animations.MediaGlow": """public class MediaGlow {public static void refreshEnabled(){}}""",
        "BackupEntry": r"""
        import android.content.SharedPreferences;
        import com.google.gson.*;
        import app.heartgram.settings.PortablePreferences;
        import app.heartgram.HeartGramPrefs;
        import java.util.*;
        public class BackupEntry {
            static class Prefs implements SharedPreferences,SharedPreferences.Editor {
                Map<String,Object> entries=new LinkedHashMap<>();
                public Map<String,Object> getAll(){return entries;}
                public Editor edit(){return this;}
                public Editor putBoolean(String key,boolean v){entries.put(key,v);return this;}
                public Editor putInt(String key,int v){entries.put(key,v);return this;}
                public Editor putString(String key,String v){entries.put(key,v);return this;}
                public boolean commit(){return true;}
            }
            static class JSONObject {
                final JsonObject json = new JsonObject();
                JSONObject(){}
                JSONObject(Map<String,Object> map){map.forEach((key,value) -> json.add(key,new Gson().toJsonTree(value)));}
                void put(String key,JSONObject value){json.add(key,value.json);}
                void put(String key,String value){json.addProperty(key,value);}
                void put(String key,Number value){json.addProperty(key,value);}
            }
            static class JSONException extends RuntimeException {}
            static class NekoXConfig {static final int API_TYPE_CUSTOM=3;}
            static class Context {static final int MODE_PRIVATE=0;}
            static class ApplicationLoader {
                static ApplicationLoader applicationContext=new ApplicationLoader();
                static Prefs api=new Prefs();
                Prefs getSharedPreferences(String name,int mode){yes(name.equals("nekox_config"),name);return api;}
            }
            static class FileLog {static void e(Throwable error){throw new AssertionError(error);}}
            static class AndroidUtilities {static void runOnUIThread(Runnable r){r.run();}}
            static class MonetHelper {static void refreshPalette(){}}
            static class Neko {
                NEKO_SECTIONS
                API_HELPERS
                static JsonObject exportApi(boolean isCloud,boolean includeApiKeys){
                    JSONObject configJson=new JSONObject();
                    API_EXPORT
                    return configJson.json;
                }
                static JsonObject export(){
                    JSONObject configJson=new JSONObject();
                    NEKO_EXPORT
                    return configJson.json;
                }
                static int restore(JsonObject configJson){
                    NEKO_IMPORT
                    return portableRestored;
                }
                static List<String> permitted(JsonObject configJson){
                    List<String> approved=new ArrayList<>();
                    for(var element: configJson.entrySet()){
                        String spName=element.getKey();
                        NEKO_GATE
                        approved.add(spName);
                    }
                    return approved;
                }
            }
            static class Etg {
                ETG_CODEC
                static int recognize(JsonObject root){
                    int count=0;
                    ETG_COUNT
                    return count;
                }
            }
            static void yes(boolean condition,String failure){if(!condition)throw new AssertionError(failure);}
            static String[] modern = {
                "player_sleep_timer_enabled","voice_timestamp_bookmarks_enabled","hg4_chat_search_smart",
                "folder_rich_previews","monet_panels","monet_bubbles","monet_accents","revision_diff","jump_undo",
                "reply_thread_highlight","storyPrivacyAlways","battery_saver_effects",
                "reply_full_quote","personal_chat_pin","panel_pinch","inline_highlights",
                "message_menu_elevated","md3_expressive","monet_expressive",
                "bubble_enabled","bubble_other_themes","wallpaper_blur","haptic_enabled",
                "haptic_group_navigation", "haptic_group_chat", "haptic_group_media", "haptic_group_player", "haptic_group_controls"
            };
            static String[] privateKeys = {
                "token_account","hwid","rounddual_available","badge_list_etag","badge_list_cache",
                "folder_rich_previews_1042_4","storyPrivacyAlways_887","personal_chat_pin_8",
                "player_sleep_timer_deadline","voice_timestamp_bookmarks_1243","chat_history","search_history",
                "dialog_451_profile","story_recent_ids","unknown","webview_permissions","analytics","debug_menu"
            };
            public static void main(String[] args) {
                Prefs api=ApplicationLoader.api, local=new Prefs();
                api.putInt("custom_api",3).putInt("custom_app_id",123).putString("custom_app_hash","a".repeat(32));
                api.putString("obsolete","private");
                yes(Neko.exportApi(false,false).size()==0 && Neko.exportApi(true,true).size()==0,"API export without opt-in");
                var saved=Neko.exportApi(false,true).getAsJsonObject("nekox_config");
                yes(saved.size()==3 && !saved.has("obsolete"),"unexpected API keys");
                Neko.importCustomApi(saved,local);
                var expectedApi=Map.of("custom_api",3,"custom_app_id",123,"custom_app_hash","a".repeat(32));
                yes(local.entries.equals(expectedApi),"valid legacy API selection did not round-trip");
                for(String key: expectedApi.keySet()){
                    var partial=saved.deepCopy();
                    partial.remove(key);
                    Prefs existing=new Prefs(); existing.putInt("custom_api",0);
                    Neko.importCustomApi(partial,existing);
                    yes(existing.entries.equals(Map.of("custom_api",0)),"partial API import overwrote local settings");
                }
                var invalid=saved.deepCopy();
                invalid.addProperty("custom_app_id",4294967297L);
                invalid.addProperty("custom_app_id_float",1.25);
                Prefs untouched=new Prefs();
                Neko.importCustomApi(invalid,untouched);
                yes(untouched.entries.isEmpty(),"malformed API id accepted");
                api.entries.remove("custom_app_hash");
                yes(Neko.exportApi(false,true).size()==0,"selector exported without credentials");
                Prefs from=new Prefs(); HeartGramPrefs.current=from;
                for(int i=0;i<modern.length;i++) from.putBoolean(modern[i], (i%2)==1);
                for(String key:privateKeys) from.putBoolean(key,true);
                from.putInt("am_style",11).putInt("anim_style",6).putInt("tiles_bright",-20).putInt("monet_seed",0xffa114be);
                from.putInt("bubble_in_color",0xffeea114).putInt("bubble_in_opacity", 85).putInt("bubble_in_dim", -95).putInt("bubble_in_text",3);
                from.putInt("bubble_out_color",0).putInt("bubble_out_opacity",20).putInt("bubble_out_dim",100).putInt("bubble_out_text",1);
                from.putInt("haptic_profile",3).putInt("haptic_power",0).putInt("haptic_density",1);
                from.putInt("inline_highlight_types",1);
                String[] actions={"tab","folder","open","back","list","context","menu_item","menu","reaction","reply","select","send",
                        "record","emoji","text","gallery","viewer","camera","editor","story","call","play","skip","seek",
                        "options","switch","slider","picker","drag","dialog","key","error","web","effect","boundary"};
                from.putInt("haptic_boundary_strength",4).putInt("haptic_skip_strength",1);
                for(int i=0;i<actions.length;i++) from.putInt("haptic_"+actions[i],i%12);
                from.putInt("wallpaper_tint",40).putInt("wallpaper_dim",60);
                from.putString("wallpaper_video_uri","content://gallery/private").putBoolean("wallpaper_video_grant",true);
                from.putInt("message_menu_style",3).putInt("emoji_grid",-1).putInt("gif_grid",1).putInt("sticker_grid",0);
                from.putBoolean("md3_menus",false).putBoolean("status_loop",false);
                from.putBoolean("attachment_quick_grid", true).putString("attachment_grid_actions","camera,poll,location");
                JsonObject exportedJson=Neko.export();
                JsonObject exportedEtg=new JsonObject(); Etg.exportHeartGram(exportedEtg);
                yes(exportedJson.equals(exportedEtg),"wire formats diverged");
                JsonObject roundTrip=exportedJson.getAsJsonObject(PortablePreferences.SECTION);
                for(String key: privateKeys) yes(!roundTrip.has(key),"private setting exported: "+key);
                yes(!roundTrip.has("wallpaper_video_uri") && !roundTrip.has("wallpaper_video_grant"), "local document leaked");
                int expected=42+9+actions.length+3;
                yes(roundTrip.get("inline_highlight_types").getAsInt()==1,"currency-only highlights lost");
                yes(roundTrip.size()==expected,"known legacy and new values missing");
                yes(!roundTrip.has("attachment_grid_actions") && !roundTrip.has("attachment_quick_grid"), "retired grid exported");
                HeartGramPrefs.current = new Prefs();
                yes(Etg.recognize(exportedJson)==expected && Etg.importHeartGram(exportedJson)==expected,"default JSON to ETG");
                yes(Neko.export().equals(exportedJson),"ETG restore round trip");
                var split = exportedJson.deepCopy();
                var palette = split.getAsJsonObject(PortablePreferences.SECTION);
                palette.addProperty("bubble_out_enabled", !palette.get("bubble_enabled").getAsBoolean());
                palette.addProperty("bubble_out_other_themes", !palette.get("bubble_other_themes").getAsBoolean());
                yes(Neko.restore(split)==expected+2 && Neko.export().equals(split), "independent bubble flags");
                yes(Etg.importHeartGram(exportedJson)==expected, "old backup after split settings");
                var old = Neko.export().getAsJsonObject(PortablePreferences.SECTION);
                yes(old.get("bubble_out_enabled").equals(old.get("bubble_enabled")) &&
                    old.get("bubble_out_other_themes").equals(old.get("bubble_other_themes")), "old backup must restore both sides");
                Prefs restored=new Prefs(); HeartGramPrefs.current=restored;
                yes(Neko.restore(exportedEtg)==expected,"ETG to default JSON");
                yes(Boolean.FALSE.equals(restored.entries.get("player_sleep_timer_enabled")) &&
                    Boolean.FALSE.equals(restored.entries.get("md3_menus")), "explicit false lost");
                var legacy = JsonParser.parseString("{\"heartgram_ui\":{\"attachment_quick_grid\":true,"
                    + "\"attachment_grid_actions\":\"camera,poll\"}}");
                yes(Etg.recognize(legacy.getAsJsonObject())==0 && Etg.importHeartGram(legacy.getAsJsonObject())==0
                    && Neko.restore(legacy.getAsJsonObject())==0, "retired grid was imported");
                yes(!restored.entries.containsKey("attachment_quick_grid") && !restored.entries.containsKey("attachment_grid_actions"),
                    "retired keys changed device preferences");
                JsonObject hostile=JsonParser.parseString(
                    "{\"heartgram_ui\":{\"monet_bubbles\":\"false\",\"reply_thread_highlight\":1,"
                    + "\"haptic_boundary_strength\":5,\"haptic_power_strength\":3,\"haptic_play_strength\":0,\"haptic_profile\":4,\"haptic_play\":-1,\"haptic_skip\":12,\"haptic_enabled\":1,"
                    + "\"bubble_in_text\":4,\"bubble_out_dim\":-101,\"bubble_in_opacity\":19,\"bubble_out_color\":1,\"wallpaper_tint\":41,\"wallpaper_blur\":null,"
                    + "\"chat_input_height\":2147483648,\"folder_style\":1.5,\"am_style\":12,"
                    + "\"attachment_grid_actions\":\"poll,poll,unknown\",\"md3_menus\":[],\"message_menu_style\":4,\"emoji_grid\":-2,"
                    + "\"analytics\":true,\"debug_menu\":true,\"token_x\":true,\"personal_chat_pin_4\":true},"
                    + "\"heartgram_badge_auth\":{\"token\":\"x\"}, \"heartgram_folder_preview\":{},"
                    + "\"heartgram_voice_marks\":{},\"../../private\":{},\"mainconfig\":{}}"
                ).getAsJsonObject();
                var before = new LinkedHashMap<>(restored.entries);
                yes(Etg.recognize(hostile)==0 && Etg.importHeartGram(hostile)==0 && Neko.restore(hostile)==0,
                    "malformed value accepted");
                yes(restored.entries.equals(before),"malformed input overwrote existing state");
                JsonObject fonts = new JsonObject();
                fonts.addProperty("font_fallbacks_12","54,20,13");
                fonts.addProperty("font_fallbacks_20","");
                fonts.addProperty("font_fallbacks_31","31,20");
                fonts.addProperty("font_fallbacks_32","11,11");
                fonts.addProperty("font_fallbacks_33","/path/to/file");
                fonts.addProperty("font_fallbacks_bad","39");
                fonts.addProperty("font_fallbacks_40",1);
                yes(PortablePreferences.apply(restored, fonts) == 2, "invalid font settings imported");
                var ids = PortablePreferences.exportJson(restored);
                yes(ids.get("font_fallbacks_12").getAsString().equals("54,20,13")
                    && ids.get("font_fallbacks_20").getAsString().isEmpty(), "lost font order");
                JsonObject single = new JsonObject();
                single.addProperty("font_choice",12);
                single.addProperty("font_fallback",55);
                PortablePreferences.apply(restored, single);
                yes(restored.entries.get("font_fallbacks_12").equals("55"), "legacy font restore");
                yes(Neko.permitted(hostile).equals(List.of("mainconfig")), "untrusted store name passed gate");
            }
        }
        """.replace("NEKO_SECTIONS",neko_sections).replace("NEKO_EXPORT",neko_export)
           .replace("API_HELPERS",api_helpers).replace("API_EXPORT",api_export)
           .replace("NEKO_IMPORT",neko_import).replace("NEKO_GATE",neko_gate)
           .replace("ETG_CODEC",etg_codec).replace("ETG_COUNT",etg_count),
    }
    sources = [JAVA/"app/heartgram/settings/PortablePreferences.java", JAVA/"app/heartgram/settings/FontFallbacks.java"]
    for name, body in src.items():
        package, _, cls = name.rpartition(".")
        file = tmp_path / (name.replace(".", "/") + ".java")
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text((f"package {package}; " if package else "") + body, encoding="utf-8")
        sources.append(file)
    subprocess.run([compiler, "-cp", jars[0], "-encoding", "UTF-8", "-d", tmp_path, *sources], check=True, timeout=30)
    subprocess.run([runtime, "-cp", os.pathsep.join(map(str, (tmp_path, jars[0]))), "BackupEntry"], check=True, timeout=10)
