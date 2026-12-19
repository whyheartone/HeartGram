package app.heartgram.settings;

import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.widget.TextView;
import android.widget.Toast;
import java.io.*;
import java.net.URL;
import java.util.Locale;
import org.telegram.messenger.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import app.heartgram.HeartGramPrefs;
import static app.heartgram.HeartGramLabels.tr;

public final class FontLibrary {
    public static final int REQUEST = 4821;
    private static final String[] FAMILIES = {"Inter","Roboto","Montserrat","Open Sans","Nunito","Lobster","Rubik","Oswald","Raleway","Manrope"};
    private static final String[] AXES = {"opsz,wght","wdth,wght","wght","wdth,wght","wght","","wght","wght","wght","wght"};
    private final BaseFragment host;
    private final Runnable changed;
    private static volatile Typeface active;
    private static volatile boolean loaded;
    private boolean busy;

    public FontLibrary(BaseFragment host, Runnable changed) { this.host = host; this.changed = changed; }

    private static File file(int choice) {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), "hg-font-" + choice + ".ttf");
    }

    public static Typeface resolve(String path) {
        if (!path.equals(AndroidUtilities.TYPEFACE_ROBOTO_REGULAR) && !path.equals(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM)
                && !path.equals(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM_ITALIC) && !path.equals(AndroidUtilities.TYPEFACE_ROBOTO_EXTRA_BOLD)
                && !path.equals(AndroidUtilities.TYPEFACE_ROBOTO_ITALIC)) return null;
        return face(path.contains("medium") ? 500 : path.contains("bold") ? 800 : 400, path.contains("italic"));
    }

    public static Typeface face(int weight, boolean italic) {
        if (ApplicationLoader.applicationContext == null) return null;
        if (!loaded) synchronized (FontLibrary.class) {
            if (!loaded) {
                int id = HeartGramPrefs.prefs().getInt("font_choice",0);
                if (id > 0 && id <= 11 && file(id).isFile()) {
                    try { active = Typeface.createFromFile(file(id)); } catch (RuntimeException ignored) {}
                }
                loaded = true;
            }
        }
        if (active == null) return null;
        weight = Math.max(100, Math.min(900, weight + HeartGramPrefs.prefs().getInt("font_weight",400) - 400));
        if (Build.VERSION.SDK_INT >= 28) return Typeface.create(active, weight, italic);
        return Typeface.create(active, (weight >= 500 ? Typeface.BOLD : 0) | (italic ? Typeface.ITALIC : 0));
    }

    private AlertDialog.Builder dialog(String title) {
        return new AlertDialog.Builder(host.getParentActivity(),host.getResourceProvider()).setTitle(title);
    }

    public void show() {
        if (busy || host.getParentActivity() == null) return;
        String[] items = {tr("По умолчанию","Default"), tr("Загрузить из файла","Import file"), "Google Fonts",
                tr("Начертание","Weight"), tr("Последний файл","Last imported file")};
        dialog(tr("Шрифты","Fonts")).setItems(file(1).isFile() ? items : java.util.Arrays.copyOf(items,4), (d,i) -> {
            if (i == 0) select(0);
            if (i == 1) host.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQUEST);
            if (i == 2) host.showDialog(dialog("Google Fonts").setItems(FAMILIES,(x,index) -> load(index+2,null)).create());
            if (i == 3) host.showDialog(dialog(tr("Начертание","Weight")).setItems(new String[]{"Light","Regular","Medium","SemiBold","Bold"},(x,index) -> {
                HeartGramPrefs.prefs().edit().putInt("font_weight",300+index*100).apply();
                changed.run();
            }).create());
            if (i == 4) load(1,null);
        }).show();
    }

    private void select(int choice) {
        HeartGramPrefs.prefs().edit().putInt("font_choice",choice).apply();
        changed.run();
    }

    public void importFile(Uri uri) {
        if ("content".equals(uri.getScheme())) load(1,uri);
    }

    private InputStream download(int i) throws IOException {
        String family = FAMILIES[i].replace(" ","");
        String suffix = AXES[i].isEmpty() ? "-Regular" : "%5B"+AXES[i]+"%5D";
        java.net.URLConnection conn = new URL("https://raw.githubusercontent.com/google/fonts/main/ofl/"
                + family.toLowerCase(Locale.ROOT)+"/"+family+suffix+".ttf").openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        return conn.getInputStream();
    }

    private void load(int id, Uri uri) {
        if (busy) return;
        busy = true;
        Toast.makeText(ApplicationLoader.applicationContext,tr("Загрузка шрифта…","Loading font…"),Toast.LENGTH_SHORT).show();
        Utilities.externalNetworkQueue.postRunnable(() -> {
            File dest = file(id);
            File tmp = null;
            try {
                if (uri != null || !dest.isFile()) {
                    tmp = File.createTempFile("font", ".tmp",dest.getParentFile());
                    try (InputStream in = uri == null ? download(id-2) : ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri);
                         FileOutputStream out = new FileOutputStream(tmp)) {
                        byte[] buffer = new byte[16384];
                        int total = 0;
                        for (int n; (n=in.read(buffer)) != -1;) {
                            if ((total += n) > 16*1024*1024) throw new IOException();
                            out.write(buffer,0,n);
                        }
                    }
                    try (DataInputStream in = new DataInputStream(new FileInputStream(tmp))) {
                        int magic = in.readInt();
                        if (magic != 0x10000 && magic != 0x4f54544f) throw new IOException();
                    }
                }
                File pending = tmp;
                Typeface font = Typeface.createFromFile(tmp == null ? dest : tmp);
                AndroidUtilities.runOnUIThread(() -> {
                    busy = false;
                    if (host.getParentActivity() == null) { if (pending != null) pending.delete(); return; }
                    TextView sample = new TextView(host.getParentActivity());
                    sample.setTypeface(font);
                    sample.setTextSize(20);
                    sample.setTextColor(org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_dialogTextBlack,host.getResourceProvider()));
                    int pad = AndroidUtilities.dp(22);
                    sample.setPadding(pad,pad,pad,pad);
                    sample.setText("Привет! Как дела?\nThe quick brown fox · 0123456789");
                    AlertDialog preview = dialog(id == 1 ? tr("Мой шрифт","My font") : FAMILIES[id-2]).setView(sample)
                            .setPositiveButton(tr("Применить","Apply"),(d,w) -> {
                                if (pending == null || pending.renameTo(dest)) select(id);
                                else error();
                            }).setNegativeButton(LocaleController.getString(R.string.Cancel),null).create();
                    preview.setOnDismissListener(d -> { if (pending != null) pending.delete(); });
                    host.showDialog(preview);
                });
            } catch (Exception ex) {
                if (tmp != null) tmp.delete();
                AndroidUtilities.runOnUIThread(this::error);
            }
        });
    }

    private void error() {
        busy = false;
        Toast.makeText(ApplicationLoader.applicationContext,tr("Не удалось загрузить шрифт","Unable to load font"),Toast.LENGTH_SHORT).show();
    }
}
