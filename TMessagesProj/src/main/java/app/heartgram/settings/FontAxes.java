package app.heartgram.settings;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/** Inspect an imported TTF/OTF on the installer thread, independent of its file name. */
final class FontAxes {
    private FontAxes() {}

    // OpenType table directory and https://learn.microsoft.com/typography/opentype/spec/fvar
    static boolean hasWeight(File file) {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            int magic = in.readInt();
            if (magic != 0x00010000 && magic != 0x4f54544f) return false;
            int tables = in.readUnsignedShort();
            long size = in.length();
            if (tables > 4095 || 12L + 16L * tables > size) return false;
            for (int i = 0; i < tables; i++) {
                in.seek(12L + i * 16L);
                if (in.readInt() != 0x66766172) continue; // fvar
                in.readInt(); // checksum
                long offset = in.readInt() & 0xffffffffL;
                long length = in.readInt() & 0xffffffffL;
                if (offset < 12L + 16L * tables || length < 16 || offset + length > size) return false;
                in.seek(offset);
                if (in.readUnsignedShort() != 1) return false;
                in.readUnsignedShort(); // minor version
                int start = in.readUnsignedShort();
                in.readUnsignedShort(); // reserved
                int count = in.readUnsignedShort();
                int stride = in.readUnsignedShort();
                if (start < 16 || stride < 20 || count > 256 || start + (long) count * stride > length) return false;
                for (int n = 0; n < count; n++) {
                    in.seek(offset + start + (long) n * stride);
                    if (in.readInt() != 0x77676874) continue; // wght
                    int min = in.readInt();
                    int normal = in.readInt();
                    int max = in.readInt();
                    return min < max && min <= normal && normal <= max;
                }
                return false;
            }
        } catch (IOException ignored) {
            // Unsupported or incomplete metadata should not prevent loading a regular face.
        }
        return false;
    }
}
