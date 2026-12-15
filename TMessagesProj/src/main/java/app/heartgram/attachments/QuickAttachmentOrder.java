package app.heartgram.attachments;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;

public final class QuickAttachmentOrder {
    public static final String DEFAULT_ACTIONS = "gallery,camera,file,music,location,contact";
    public static final int CAPACITY = 6;
    public static final List<String> OPTIONS = List.of("gallery", "camera", "file", "music", "location", "contact", "poll");

    private QuickAttachmentOrder() {}

    public static List<String> parse(String stored) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        if (stored != null) {
            for (String value : stored.split(",")) {
                String id = value.trim();
                if (OPTIONS.contains(id)) unique.add(id);
                if (unique.size() == CAPACITY) break;
            }
        }
        return new ArrayList<>(unique);
    }

    public static List<String> available(String stored, Predicate<String> supported) {
        List<String> list = parse(stored);
        list.removeIf(id -> !supported.test(id));
        return list;
    }
}
