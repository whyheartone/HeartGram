package app.exteraless.plugins;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** One private copy for metadata, source preview, permission analysis and installation. */
final class PluginInstallSnapshot implements AutoCloseable {
    private static final long LIMIT = 128L * 1024 * 1024;
    final File file;
    private final byte[] digest;

    private PluginInstallSnapshot(File file, byte[] digest) {
        this.file = file;
        this.digest = digest;
    }

    interface Opener {
        InputStream open() throws IOException;
    }

    static PluginInstallSnapshot capture(File source, File cache) throws IOException {
        if (!source.isFile() || source.length() <= 0 || source.length() > LIMIT) {
            throw new IOException("Invalid plugin size");
        }
        return capture(() -> new FileInputStream(source), source.getName(), cache);
    }

    static PluginInstallSnapshot capture(Opener source, String filename, File cache) throws IOException {
        String name = filename.toLowerCase(Locale.ROOT);
        String suffix = name.endsWith(".eaf") || name.endsWith(".eaf.zip") ? ".eaf"
                : name.endsWith(".elyx") || name.endsWith(".elyx.zip") ? ".elyx" : ".plugin";
        File copy = File.createTempFile("hg-install-", suffix, cache);
        try {
            return new PluginInstallSnapshot(copy, copyAndHash(source, copy));
        } catch (IOException | RuntimeException e) {
            copy.delete();
            throw e;
        }
    }

    boolean sameContent(PluginInstallSnapshot other) {
        return other != null && MessageDigest.isEqual(digest, other.digest);
    }

    static boolean isArchive(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return in.read() == 'P' && in.read() == 'K' && in.read() == 3 && in.read() == 4;
        }
    }

    private static byte[] copyAndHash(Opener source, File dst) throws IOException {
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        try (InputStream in = source.open(); FileOutputStream out = new FileOutputStream(dst)) {
            if (in == null) throw new IOException("Missing plugin stream");
            byte[] buf = new byte[32768];
            long total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > LIMIT) throw new IOException("Plugin exceeds size limit");
                sha.update(buf, 0, n);
                out.write(buf, 0, n);
            }
            if (total == 0) throw new IOException("Empty plugin");
        }
        return sha.digest();
    }

    // Only the verified, complete file replaces the old version. Staging files
    // are not discoverable as plugins and reside on the destination filesystem.
    static void publish(File source, File dest, PluginInstallSnapshot reviewed) throws IOException {
        File stage = File.createTempFile("hg-stage-", ".tmp", dest.getParentFile());
        try {
            byte[] digest = copyAndHash(() -> new FileInputStream(source), stage);
            if (reviewed != null && !MessageDigest.isEqual(reviewed.digest, digest)) {
                throw new IOException("The reviewed plugin changed. Open the file again.");
            }
            if (!stage.renameTo(dest)) throw new IOException("Could not save plugin");
        } finally {
            if (stage.exists()) stage.delete();
        }
    }

    @Override public void close() {
        file.delete();
    }
}
