package app.heartgram.settings;

import android.graphics.Typeface;
import android.os.Build;
import android.net.Uri;
import app.heartgram.HeartGramPrefs;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import java.io.*;
import java.util.*;
import java.net.URL;

public final class FontLibrary {
    record Family(int id, String name, String category, boolean cyrillic, String[] paths) {}
    static final ArrayList<Family> catalog = new ArrayList<>();
    private static volatile Typeface active;
    private static volatile boolean loaded;
    private static final Map<Integer, Typeface> legacyFaces = new HashMap<>();
    static File file(int id, int style) {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), "hg-font-" + id + (style==0 ? "" : "-"+style) + ".ttf");
    }

    private static File metricsCache(File source) {
        return new File(ApplicationLoader.applicationContext.getCacheDir(), "ui1-" + source.getName());
    }

    private static File uiFile(File source) {
        if (!source.isFile()) return source;
        File cached = metricsCache(source);
        return cached.isFile() && cached.lastModified() == source.lastModified()
                && cached.length() == source.length() ? cached : source;
    }

    static void removeFiles(int id) {
        for (int i = 0; i < 8; i++) {
            File source = file(id, i);
            source.delete();
            metricsCache(source).delete();
        }
    }

    // Only installed user fonts go through this path. Never rewrite a mapped
    // file in place, even if Android evicts the cache during a session.
    private static boolean prepareFamily(int id) {
        if (id <= 0) return false;
        boolean updated = false;
        for (int i = 0; i < 8; i++) {
            File source = file(id, i);
            long length = source.length();
            if (length < 12 || length > 16 * 1024 * 1024 || !uiFile(source).equals(source)) continue;
            long modified = source.lastModified();
            File tmp = null;
            try {
                byte[] data = new byte[(int) length];
                try (DataInputStream in = new DataInputStream(new FileInputStream(source))) {
                    in.readFully(data);
                }
                if (!FontLineMetrics.normalize(data)) continue;
                File cached = metricsCache(source);
                tmp = File.createTempFile("ui-font-", ".tmp", cached.getParentFile());
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    out.write(data);
                }
                if (Build.VERSION.SDK_INT >= 26) {
                    if (new Typeface.Builder(tmp).build() == null) continue;
                } else {
                    Typeface.createFromFile(tmp);
                }
                if (modified == source.lastModified() && length == source.length()
                        && tmp.setLastModified(modified) && tmp.renameTo(cached)) updated = true;
            } catch (IOException | RuntimeException ignored) {
                // Cache creation is optional. The installed face remains usable.
            } finally {
                if (tmp != null && tmp.exists()) tmp.delete();
            }
        }
        return updated;
    }

    public static void prepareActiveMetrics(Runnable refreshed) {
        int id = choice();
        if (id <= 0) return;
        List<Integer> backups = fallbacks(id);
        org.telegram.messenger.Utilities.globalQueue.postRunnable(() -> {
            boolean changed = prepareFamily(id);
            for (int backup : backups) changed |= prepareFamily(backup);
            if (changed) AndroidUtilities.runOnUIThread(() -> {
                if (id != choice() || !backups.equals(fallbacks(id))) return;
                reset();
                if (refreshed != null) refreshed.run();
            });
        });
    }
    static synchronized void readCatalog() throws IOException {
        if (!catalog.isEmpty()) return;
        ArrayList<Family> result = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(ApplicationLoader.applicationContext.getAssets().open("hg-fonts.tsv"), "UTF-8"))) {
            for (String line; (line=in.readLine())!=null;) {
                String[] x = line.split("\t");
                result.add(new Family(Integer.parseInt(x[0]),x[1],x[2],"1".equals(x[3]),Arrays.copyOfRange(x,4,x.length)));
            }
        }
        catalog.addAll(result);
    }

    static boolean variable(int id,int index) {
        return Build.VERSION.SDK_INT>=26 && (HeartGramPrefs.prefs().getInt("font_axes_"+id,0) & (1<<index))!=0;
    }
    static int styleCount(int id) {
        return HeartGramPrefs.prefs().getInt("font_style_count_" + id, -1);
    }

    private static int styleKey(Typeface face) {
        int weight = Build.VERSION.SDK_INT >= 28 ? face.getWeight() : face.isBold() ? 700 : 400;
        return weight * 2 + (face.isItalic() ? 1 : 0);
    }

    static Map<Integer, Typeface> styles(int id, int axes) {
        Map<Integer, Typeface> result = new TreeMap<>();
        for (int i = 0; i < 8; i++) {
            File source = uiFile(file(id, i));
            if (!source.isFile()) continue;
            try {
                Typeface face = Typeface.createFromFile(source);
                if (result.containsKey(styleKey(face))) continue;
                result.put(styleKey(face), face);
                if (Build.VERSION.SDK_INT >= 26 && (axes & (1 << i)) != 0) {
                    Typeface bold = new Typeface.Builder(source).setFontVariationSettings("'wght' 700")
                            .setWeight(700).setItalic(face.isItalic()).build();
                    if (bold != null && !result.containsKey(styleKey(bold))) result.put(styleKey(bold), bold);
                }
            } catch (RuntimeException ignored) {
                // A missing sibling does not invalidate the other styles.
            }
        }
        return result;
    }

    static Map<Integer, Typeface> styles(int id) {
        return styles(id, HeartGramPrefs.prefs().getInt("font_axes_" + id, 0));
    }

    // Reindex pre-existing imports once, off the UI thread when the font list is opened.
    static boolean indexStyles(int id) {
        if (styleCount(id) >= 0) return false;
        int axes = HeartGramPrefs.prefs().getInt("font_axes_" + id, 0);
        for (int i = 0; i < 8; i++) {
            File source = file(id, i);
            if (source.isFile() && FontAxes.hasWeight(source)) axes |= 1 << i;
        }
        int count = styles(id, axes).size();
        if (!file(id, 0).isFile()) return false;
        HeartGramPrefs.prefs().edit().putInt("font_axes_" + id, axes)
                .putInt("font_style_count_" + id, count).apply();
        return true;
    }

    static int effectiveChoice() {
        int id = choice();
        return id > 0 && file(id, 0).isFile() && face(400, false) != null ? id : 0;
    }

    static int choice() { return HeartGramPrefs.prefs().getInt("font_choice",0); }
    static ArrayList<Integer> fallbacks(int primary) {
        if (primary <= 0 || Build.VERSION.SDK_INT < 29) return new ArrayList<>();
        var prefs = HeartGramPrefs.prefs();
        return FontFallbacks.read(primary, prefs.getString(FontFallbacks.key(primary), null),
                primary == choice() ? prefs.getInt("font_fallback", 0) : 0);
    }

    // Bind the old single fallback to the family it belonged to before switching fonts.
    static void rememberFallbacks(android.content.SharedPreferences.Editor editor, int primary, List<Integer> order) {
        if (primary > 0) editor.putString(FontFallbacks.key(primary), FontFallbacks.encode(order));
        editor.remove("font_fallback");
    }

    static void forgetFamily(android.content.SharedPreferences.Editor editor, int id) {
        var prefs = HeartGramPrefs.prefs();
        if (prefs.getInt("font_fallback", 0) == id || choice() == id) editor.remove("font_fallback");
        editor.remove(FontFallbacks.key(id));
        for (var entry : prefs.getAll().entrySet()) {
            int primary = FontFallbacks.primaryOf(entry.getKey());
            if (primary == 0 || primary == id || !(entry.getValue() instanceof String value)) continue;
            var order = FontFallbacks.read(primary, value, 0);
            if (order.remove(Integer.valueOf(id))) editor.putString(entry.getKey(), FontFallbacks.encode(order));
        }
    }
    static void reset() {
        synchronized (FontLibrary.class) {
            loaded = false;
            active = null;
            legacyFaces.clear();
        }
        AndroidUtilities.clearTypefaceCache();
        Theme.refreshDialogTypefaces();
        Theme.refreshChatTypefaces();
    }

    @android.annotation.TargetApi(29)
    private static android.graphics.fonts.FontFamily family(int id) throws IOException {
        // A modern platform matches a variable face at the requested weight. Adding
        // a second instance pinned at 700 can win the nearest-style match at 600,
        // turning the user's SemiBold into Bold. Keep older and mixed families as-is.
        boolean useNativeWeights = Build.VERSION.SDK_INT >= 36;
        if (useNativeWeights) {
            for (int i = 0; i < 8; i++) {
                if (file(id, i).isFile() && !variable(id, i)) {
                    useNativeWeights = false;
                    break;
                }
            }
        }
        android.graphics.fonts.FontFamily.Builder result = null;
        HashSet<android.graphics.fonts.FontStyle> seen = new HashSet<>();
        for (int i=0;i<8;i++) {
            File f = uiFile(file(id,i));
            if (!f.isFile()) continue;
            android.graphics.fonts.Font font = new android.graphics.fonts.Font.Builder(f).build();
            if (!seen.add(font.getStyle())) continue;
            if (result==null) result = new android.graphics.fonts.FontFamily.Builder(font);
            else result.addFont(font);
            if (!useNativeWeights && variable(id,i)) {
                android.graphics.fonts.Font bold = new android.graphics.fonts.Font.Builder(f)
                        .setFontVariationSettings("'wght' 700").setWeight(700)
                        .setSlant(font.getStyle().getSlant()).build();
                if (seen.add(bold.getStyle())) result.addFont(bold);
            }
        }
        if (result==null) throw new IOException();
        return result.build();
    }
    static Typeface preview(int id, List<Integer> backups) {
        if (id<=0 || !file(id,0).exists()) return null;
        if (Build.VERSION.SDK_INT>=29) {
            try {
                Typeface.CustomFallbackBuilder builder = new Typeface.CustomFallbackBuilder(family(id));
                for (int backup : backups) {
                    if (backup <= 0 || backup == id || !file(backup, 0).isFile()) continue;
                    try {
                        builder.addCustomFallback(family(backup));
                    } catch (IOException | RuntimeException e) {
                        // Keep every style of the primary family if the optional file cannot load.
                        org.telegram.messenger.FileLog.e(e);
                    }
                }
                return builder.build();
            } catch (Exception ignored) {}
        }
        try { return Typeface.createFromFile(uiFile(file(id,0))); } catch (RuntimeException ignored) { return null; }
    }

    public static Typeface resolve(String path) {
        if (!path.equals(AndroidUtilities.TYPEFACE_ROBOTO_REGULAR) && !path.equals(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM)
                && !path.equals(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM_ITALIC) && !path.equals(AndroidUtilities.TYPEFACE_ROBOTO_EXTRA_BOLD)
                && !path.equals(AndroidUtilities.TYPEFACE_ROBOTO_ITALIC)) return null;
        return face(path.contains("medium") ? 500 : path.contains("bold") ? 800 : 400, path.contains("italic"));
    }

    /** Plugin-provided sheets can contain plain framework widgets created at runtime. */
    public static void styleSheet(android.view.View root) {
        if (face(400, false) != null) styleSheetChild(root);
    }

    private static boolean isActiveFace(Typeface typeface) {
        Typeface family = active;
        if (family == null || typeface == null) return false;
        if (Build.VERSION.SDK_INT >= 29) {
            return typeface.equals(Typeface.create(family, typeface.getWeight(), typeface.isItalic()));
        }
        // Avoid loading sibling font files just to identify a plugin's own icon font.
        synchronized (FontLibrary.class) {
            return legacyFaces.containsValue(typeface);
        }
    }

    private static void styleSheetChild(android.view.View view) {
        if (view instanceof android.widget.TextView label) {
            if (label instanceof android.widget.EditText
                    || label.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod) return;
            Typeface old = label.getTypeface();
            int style = old == null ? Typeface.NORMAL : old.getStyle();
            boolean medium = old != null && old.equals(Typeface.create("sans-serif-medium", style));
            boolean platform = old == null || medium || old.equals(Typeface.defaultFromStyle(style))
                    || old.equals(Typeface.create(Typeface.SANS_SERIF, style));
            boolean changed = false;
            if (platform) {
                Typeface replacement = face((style & Typeface.BOLD) != 0 ? 700 : medium ? 500 : 400,
                        (style & Typeface.ITALIC) != 0);
                if (replacement == null) return;
                changed = !replacement.equals(old);
                if (changed) label.setTypeface(replacement);
            }
            // Stacked plugin labels normally use WRAP_CONTENT and leave maxLines
            // unset. A tall font bounding box otherwise adds padding to EACH row,
            // including headings already set to AndroidUtilities.bold().
            boolean centered = (label.getGravity() & android.view.Gravity.VERTICAL_GRAVITY_MASK)
                    == android.view.Gravity.CENTER_VERTICAL;
            android.view.ViewGroup.LayoutParams lp = label.getLayoutParams();
            if (lp != null && lp.height == android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                    && label.getIncludeFontPadding()
                    && SettingsTextRhythm.hasExcessFontPadding(label.getPaint().getFontMetricsInt())
                    && (platform || isActiveFace(old))) {
                label.setIncludeFontPadding(false);
                if (label.isClickable() && centered) {
                    label.setMinimumHeight(Math.max(label.getMinimumHeight(), AndroidUtilities.dp(48)));
                }
            }
            if (changed && label.getMaxLines() == 1 && centered) {
                label.setIncludeFontPadding(false);
                android.graphics.Paint.FontMetricsInt fm = label.getPaint().getFontMetricsInt();
                label.setMinimumHeight(Math.max(label.getMinimumHeight(), fm.descent - fm.ascent
                        + label.getPaddingTop() + label.getPaddingBottom()));
            }
        } else if (view instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) styleSheetChild(group.getChildAt(i));
        }
    }

    public static Typeface face(int weight, boolean italic) {
        if (ApplicationLoader.applicationContext==null) return null;
        if (!loaded) synchronized (FontLibrary.class) {
            if (!loaded) {
                int primary = choice();
                active = preview(primary, fallbacks(primary));
                loaded = true;
            }
        }
        return styled(active, weight, italic);
    }

    static Typeface styled(Typeface face, int weight, boolean italic) {
        if (face==null) return null;
        weight = Math.max(100, Math.min(900, weight + HeartGramPrefs.prefs().getInt("font_weight",400) - 400));
        if (Build.VERSION.SDK_INT < 29) return legacyFace(face, weight, italic);
        return Typeface.create(face, weight, italic);
    }

    // Before CustomFallbackBuilder, createFromFile only loads one style.
    // Match installed siblings once per weight, including the wght axis on API 26–28.
    private static synchronized Typeface legacyFace(Typeface base, int weight, boolean italic) {
        int key = weight * 2 + (italic ? 1 : 0);
        Typeface cached = legacyFaces.get(key);
        if (cached != null) return cached;
        int id = choice();
        Typeface face = base;
        int distance = Integer.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            File source = uiFile(file(id, i));
            if (!source.isFile()) continue;
            try {
                Typeface candidate = i == 0 ? base : Typeface.createFromFile(source);
                boolean variableWeight = Build.VERSION.SDK_INT >= 26 && variable(id, i);
                int actual = Build.VERSION.SDK_INT >= 28 ? candidate.getWeight() : candidate.isBold() ? 700 : 400;
                int score = (candidate.isItalic() == italic ? 0 : 1000)
                        + (variableWeight ? 0 : Math.abs(actual - weight));
                if (score >= distance) continue;
                if (variableWeight) {
                    candidate = new Typeface.Builder(source).setFontVariationSettings("'wght' " + weight)
                            .setWeight(weight).setItalic(candidate.isItalic()).build();
                    if (candidate == null) continue;
                }
                face = candidate;
                distance = score;
                if (score == 0) break;
            } catch (RuntimeException ignored) {
                // A missing or unreadable sibling must not disable the primary face.
            }
        }
        if (distance != 0) face = synthesize(face, weight, italic);
        legacyFaces.put(key, face);
        return face;
    }

    private static Typeface synthesize(Typeface face, int weight, boolean italic) {
        if (Build.VERSION.SDK_INT >= 28) return Typeface.create(face, weight, italic);
        return Typeface.create(face, (weight >= 500 ? Typeface.BOLD : 0) | (italic ? Typeface.ITALIC : 0));
    }

    static int styleCount(Family family) {
        int count = 0;
        for (String path : family.paths) count += Build.VERSION.SDK_INT >= 26 && path.contains("wght") ? 2 : 1;
        return count;
    }

    // Only the regular face is needed for the sheet. The installer takes ownership on confirmation.
    static File readFont(Family family, List<Uri> uris, int index) throws IOException {
        File tmp = File.createTempFile("font", ".tmp", file(family.id, 0).getParentFile());
        try {
            InputStream source;
            if (uris != null) {
                source = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uris.get(index));
            } else {
                URL url = new URL("https://raw.githubusercontent.com/google/fonts/main/" + Uri.encode(family.paths[index], "/,"));
                java.net.URLConnection conn = url.openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(20000);
                source = conn.getInputStream();
            }
            try (InputStream in = source; FileOutputStream out = new FileOutputStream(tmp)) {
                if (in == null) throw new IOException();
                byte[] buf = new byte[16384];
                int total = 0;
                for (int n; (n = in.read(buf)) != -1;) {
                    if ((total += n) > 16777216) throw new IOException();
                    out.write(buf, 0, n);
                }
            }
            try (DataInputStream in = new DataInputStream(new FileInputStream(tmp))) {
                int magic = in.readInt();
                if (magic != 0x10000 && magic != 0x4f54544f) throw new IOException();
            }
            Typeface.createFromFile(tmp);
            return tmp;
        } catch (IOException | RuntimeException e) {
            tmp.delete();
            throw e;
        }
    }

    static void install(Family family, List<Uri> uris, File sample) throws IOException {
        int count = uris==null ? family.paths.length : uris.size();
        if (count<1 || count>8) throw new IOException();
        ArrayList<File> pending = new ArrayList<>();
        try {
            for (int i = 0; i < count; i++) {
                pending.add(i == 0 && sample != null ? sample : readFont(family, uris, i));
            }
            int axes = 0;
            for (int i = 0; i < count; i++) {
                if (FontAxes.hasWeight(pending.get(i)) || uris == null && family.paths[i].contains("wght")) {
                    axes |= 1 << i;
                }
            }
            for (int i=count-1;i>=0;i--) {
                File dest = file(family.id,i);
                if (!pending.get(i).renameTo(dest)) throw new IOException();
                metricsCache(dest).delete();
            }
            prepareFamily(family.id);
            HeartGramPrefs.prefs().edit().putString("font_name_"+family.id,family.name)
                    .putInt("font_axes_"+family.id,axes)
                    .putInt("font_style_count_" + family.id, styles(family.id, axes).size()).apply();
        } finally {
            for (File tmp:pending) if (tmp.exists()) tmp.delete();
        }
    }
}
