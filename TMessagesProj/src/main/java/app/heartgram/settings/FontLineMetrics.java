package app.heartgram.settings;

import java.nio.ByteBuffer;
import java.util.TreeMap;

/**
 * Prepare an app-private UI copy of a standalone OpenType font. Telegram's fixed
 * rows use the line metrics of assets/fonts/rregular.ttf (1900, -500 at 2048).
 * Keep glyph bounds, Windows clipping extents, outlines and variation data intact.
 * See exteraGram's FontFile.normalized() and docs/android-fork-review.md.
 */
final class FontLineMetrics {
    private FontLineMetrics() {}

    // The caller owns a scratch buffer. False means keep using the original file.
    static boolean normalize(byte[] bytes) {
        if (bytes.length < 12) return false;
        ByteBuffer data = ByteBuffer.wrap(bytes);
        int version = data.getInt(0);
        if (version != 0x00010000 && version != 0x4f54544f) return false;
        int count = data.getShort(4) & 0xffff;
        int directoryEnd = 12 + count * 16;
        if (count > 512 || directoryEnd > bytes.length) return false;
        int head = 0, horizontal = 0, os2 = 0;
        TreeMap<Integer, Integer> ranges = new TreeMap<>();
        for (int record = 12; record < directoryEnd; record += 16) {
            int offset = data.getInt(record + 8);
            int length = data.getInt(record + 12);
            if (offset < directoryEnd || (offset & 3) != 0 || length < 0 || length > bytes.length - offset) return false;
            if (length > 0) {
                var before = ranges.floorEntry(offset);
                var after = ranges.ceilingKey(offset);
                if (before != null && before.getValue() > offset || after != null && after < offset + length) return false;
                ranges.put(offset, offset + length);
            }
            switch (data.getInt(record)) {
                case 0x68656164: // head
                    if (head != 0 || length < 54 || data.getInt(offset + 12) != 0x5f0f3cf5) return false;
                    head = record;
                    break;
                case 0x68686561: // hhea
                    if (horizontal != 0 || length < 36) return false;
                    horizontal = record;
                    break;
                case 0x4f532f32: // OS/2
                    if (os2 != 0 || length < 78) return false;
                    os2 = record;
                    break;
                case 0x44534947: // DSIG
                    if (length > 8) return false;
                    break;
                case 0x4d564152: // MVAR
                    // A variable line height cannot be normalized with static values.
                    if (length < 12) return false;
                    int stride = data.getShort(offset + 6) & 0xffff;
                    int records = data.getShort(offset + 8) & 0xffff;
                    if (stride < 8 || records > (length - 12) / stride) return false;
                    for (int i = 0; i < records; i++) {
                        int tag = data.getInt(offset + 12 + stride * i);
                        if (tag == 0x68617363 || tag == 0x68647363 || tag == 0x686c6770) return false;
                    }
                    break;
            }
        }
        if (head == 0 || horizontal == 0) return false;
        int header = data.getInt(head + 8);
        int units = data.getShort(header + 18) & 0xffff;
        if (units < 16 || units > 16384) return false;
        short ascent = (short) Math.round(units * (1900f / 2048));
        short descent = (short) -Math.round(units * (500f / 2048));
        boolean changed = setLine(data, horizontal, 4, ascent, descent);
        if (os2 != 0) changed |= setLine(data, os2, 68, ascent, descent);
        if (!changed) return false;

        data.putInt(header + 8, 0);
        data.putInt(head + 4, checksum(data, header, data.getInt(head + 12)));
        data.putInt(header + 8, 0xb1b0afba - checksum(data, 0, bytes.length));
        return true;
    }

    private static boolean setLine(ByteBuffer data, int record, int relative, short ascent, short descent) {
        int table = data.getInt(record + 8);
        int start = table + relative;
        if (data.getShort(start) == ascent && data.getShort(start + 2) == descent && data.getShort(start + 4) == 0) return false;
        data.putShort(start, ascent);
        data.putShort(start + 2, descent);
        data.putShort(start + 4, (short) 0);
        data.putInt(record + 4, checksum(data, table, data.getInt(record + 12)));
        return true;
    }

    private static int checksum(ByteBuffer data, int start, int length) {
        int sum = 0;
        int end = start + length;
        while (start <= end - 4) {
            sum += data.getInt(start);
            start += 4;
        }
        for (int shift = 24; start < end; shift -= 8) sum += (data.get(start++) & 255) << shift;
        return sum;
    }
}
