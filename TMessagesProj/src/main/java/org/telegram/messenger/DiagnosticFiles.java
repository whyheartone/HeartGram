package org.telegram.messenger;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.regex.Pattern;

/** Only manages the app's own diagnostic text files, never media, database or user exports. */
final class DiagnosticFiles {
    static final int MIB = 1024 * 1024;
    static final long AGE = 7L * 24 * 60 * 60 * 1000;
    static final long LEGACY_BUDGET = 8L * MIB;
    private static final Pattern OLD = Pattern.compile(
            "[0-9]{4}_[0-9]{2}_[0-9]{2}-[0-9]{2}_[0-9]{2}_[0-9]{2}(?:_net|_mtproto)?\\.txt");
    private static final Pattern MANAGED = Pattern.compile(
            "session-(?:main|widgets|nagramx)(?:_net|_mtproto)?\\.txt(?:\\.previous)?");
    private DiagnosticFiles() {}

    static boolean managed(String name) { return MANAGED.matcher(name).matches(); }

    // Only processes explicitly declared by the application get disk logs. No shared fallback
    // path for an unidentified process; it would allow one live writer to truncate another.
    static String role(String name, String app) {
        if (app == null || name == null) return null;
        if (name.equals(app)) return "main";
        if (name.equals(app + ":widgets")) return "widgets";
        if (name.equals(app + ":nagramx")) return "nagramx";
        return null;
    }

    static boolean direct(File f) throws IOException {
        File parent = f.getParentFile();
        // Some Android/JDK canonicalizers retain the input name of a dangling symlink.
        // Unlike a truly absent file it still appears in the parent directory's listing.
        if (parent != null && !f.exists()) {
            String[] names = parent.list();
            if (names == null || Arrays.asList(names).contains(f.getName())) return false;
        }
        return parent != null && parent.getParentFile() != null && parent.isDirectory()
                && parent.getCanonicalFile().equals(new File(parent.getParentFile().getCanonicalFile(), parent.getName()))
                && f.getCanonicalFile().equals(new File(parent.getCanonicalFile(), f.getName()));
    }

    static boolean includeInExport(File file, File zip, File snapshot, boolean snapshotClosed,
                                   String appName) throws IOException {
        String name = file.getName();
        if (file.equals(zip) || name.endsWith(".zip") || !file.isFile() || !direct(file)) return false;
        if (file.equals(snapshot)) return snapshotClosed;
        return !name.startsWith("session-logcat-") && !(name.startsWith(appName + "-")
                && name.matches(Pattern.quote(appName) + "-[0-9]{10,}\\.log"));
    }

    static void expireClosed(File file, long now) throws IOException {
        if (direct(file) && file.isFile() && now - file.lastModified() > AGE) file.delete();
    }

    // Older releases used timestamped names. New writers never use these names. Run when
    // starting a log session, not on every append. Unknown files and subdirectories stay put.
    static void pruneLegacy(File dir, long now, boolean clear) {
        File[] entries = dir.listFiles();
        if (entries == null) return;
        ArrayList<File> old = new ArrayList<>();
        for (File f : entries) {
            if (!OLD.matcher(f.getName()).matches()) continue;
            try { if (direct(f) && f.isFile()) old.add(f); } catch (IOException ignored) {}
        }
        old.sort(Comparator.comparingLong(File::lastModified).reversed().thenComparing(File::getName));
        long used = 0;
        for (File f : old) {
            long length = f.length();
            if (clear || now - f.lastModified() > AGE || length > LEGACY_BUDGET - used) {
                f.delete();
            } else {
                used += length;
            }
        }
    }

    interface Open { OutputStream append(File file) throws IOException; }

    /** Single writer. Keep the current segment and precisely one previous segment. */
    static final class Ring extends OutputStream {
        private final File file, previous;
        private final int limit;
        private final Open open;
        private OutputStream out;
        private long bytes;
        private boolean disabled;
        Ring(File file, int limit, Open open) throws IOException {
            if (limit <= 0) throw new IllegalArgumentException("Invalid segment size");
            this.file = file;
            this.previous = new File(file.getParentFile(), file.getName() + ".previous");
            this.limit = limit;
            this.open = open;
            reopen();
        }
        private void reopen() throws IOException {
            if (!direct(file) || (file.exists() && !file.isFile())) throw new IOException("Invalid log target");
            out = open.append(file); // caller uses O_NOFOLLOW and requires a regular file
            bytes = file.length();
        }
        private void rotate() throws IOException {
            if (!direct(file) || !direct(previous) || (previous.exists() && !previous.isFile()))
                throw new IOException("Invalid log rotation target");
            // Android's rename replaces a closed previous segment atomically. Do not truncate
            // the current file if rotation fails. A reader with an open fd can finish exporting.
            if (!file.renameTo(previous)) throw new IOException("Cannot rotate diagnostic file");
            close();
            reopen();
        }
        @Override public synchronized void write(int b) throws IOException {
            byte[] one = {(byte)b};
            write(one, 0, 1);
        }
        @Override public synchronized void write(byte[] b, int off, int len) throws IOException {
            if (off < 0 || len < 0 || off > b.length - len) throw new IndexOutOfBoundsException();
            if (disabled) return; // already reported; don't flood logcat on every frame
            if (out == null) throw new IOException("Closed");
            try {
                while (len > 0) {
                    if (bytes >= limit || (len <= limit && bytes > limit - len)) rotate();
                    int n = (int)Math.min(len, limit - bytes);
                    out.write(b, off, n);
                    bytes += n;
                    off += n;
                    len -= n;
                }
            } catch (IOException failure) {
                disabled = true;
                try { close(); } catch (IOException ignored) {}
                throw failure;
            }
        }
        @Override public synchronized void flush() throws IOException { if (out != null) out.flush(); }
        @Override public synchronized void close() throws IOException {
            OutputStream current = out;
            out = null;
            if (current != null) current.close();
        }
    }

    // Keep only an exception signature (never its message, IDs or arguments). Preserve
    // the first complete stack for a call site and periodically let it through with a count.
    static final class Repeats {
        private static final int SLOTS = 32;
        private final String[] keys = new String[SLOTS];
        private final long[] starts = new long[SLOTS];
        private final int[] skipped = new int[SLOTS];
        private int next;
        synchronized int take(String key, long now) {
            int i = Arrays.asList(keys).indexOf(key);
            if (i < 0) {
                i = next++ % SLOTS;
                if (next == SLOTS) next = 0;
                keys[i] = key;
                starts[i] = now;
                skipped[i] = 0;
                return 0;
            }
            if (now >= starts[i] && now - starts[i] < 30_000) {
                if (skipped[i] < Integer.MAX_VALUE) skipped[i]++;
                return -1;
            }
            int count = skipped[i];
            starts[i] = now;
            skipped[i] = 0;
            return count;
        }
    }
}
