package app.heartgram.search;

import java.util.Locale;

/** Pure formatting and storage key helpers for detailed previews in chat folders. */
public final class FolderPreview {
    private FolderPreview() {}

    public static String key(long userId, int filterId) {
        return "attachment_preview_" + userId + "_" + filterId;
    }

    public static String documentName(String name) {
        if (name == null || name.isEmpty()) return null;
        String safe = name.replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]+", " ").trim();
        if (safe.isEmpty()) return null;
        int dot = safe.lastIndexOf('.');
        if (dot > 0 && safe.length() - dot >= 2 && safe.length() - dot <= 9) {
            String extension = safe.substring(dot + 1);
            if (extension.matches("[A-Za-z0-9]+")) {
                return extension.toUpperCase(Locale.ROOT) + " · " + clip(safe);
            }
        }
        return clip(safe);
    }

    private static String clip(String value) {
        if (value.length() <= 150) return value;
        int end = Character.isHighSurrogate(value.charAt(149)) ? 149 : 150;
        return value.substring(0, end) + "…";
    }
}
