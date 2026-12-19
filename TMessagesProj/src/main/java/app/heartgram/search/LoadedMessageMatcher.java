package app.heartgram.search;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** In-memory matching for one plain word; does not know about network, storage or UI. */
public final class LoadedMessageMatcher {
    public static final int MAX_MESSAGES = 240;
    public static final int MAX_TEXT = 2048;
    private static final int MAX_WORD = 48;
    private static final int MAX_RESULTS = 30;
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}]+");
    private static final Pattern RUSSIAN = Pattern.compile("[а-я]+");
    private static final String[] ENDINGS = {"иями", "ьями", "ями", "ами", "ого", "ему", "ому", "ими", "ыми",
        "иях", "ией", "иям", "ием", "ия", "ию", "ии", "ах", "ях", "ам", "ям", "ом", "ем", "ов", "ев", "ей",
        "ый", "ий", "ой", "ая", "яя", "ое", "ее", "ые", "ие", "ую", "юю", "ых", "их",
        "ы", "и", "а", "я", "е", "у", "ю", "о", "ь"};

    // Intentionally closed vocabulary: never derive a suggestion from an unknown name,
    // a token that might be private, or an arbitrary suffix that only resembles a noun.
    private static final Map<String, String> ALTERNATIVES = Map.ofEntries(
            Map.entry("партнёрами", "партнерами"), Map.entry("партнерами", "партнер"),
            Map.entry("документами", "документ"), Map.entry("прогулками", "прогулка"),
            Map.entry("файлами", "файл"), Map.entry("фотографиями", "фотография"),
            Map.entry("книгами", "книга"), Map.entry("сообщениями", "сообщение"),
            Map.entry("письмами", "письмо"), Map.entry("встречами", "встреча"),
            Map.entry("подарками", "подарок"), Map.entry("задачами", "задача"),
            Map.entry("отчётами", "отчетами"), Map.entry("отчетами", "отчет"),
            Map.entry("самолётами", "самолетами"), Map.entry("самолетами", "самолет"),
            Map.entry("ёлками", "елками"), Map.entry("елками", "елка"),
            Map.entry("тетрадями", "тетрадь"), Map.entry("телефонами", "телефон"),
            Map.entry("ёлка", "елка"), Map.entry("самолёт", "самолет"), Map.entry("отчёт", "отчет")
    );

    private LoadedMessageMatcher() {}

    /**
     * A display-only candidate for an explicitly confirmed retry. No automatic submission.
     * Exact lookup also rejects mixed scripts, entities, whitespace, punctuation and IDs.
     */
    public static String alternative(String query) {
        if (query == null || query.length() < 4 || query.length() > MAX_WORD) return null;
        return ALTERNATIVES.get(query);
    }

    private static String normalize(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    public static String plainWord(String query) {
        if (query == null || query.length() > MAX_WORD + 8) return null;
        String word = normalize(query.trim());
        return word.length() >= 2 && word.length() <= MAX_WORD && WORD.matcher(word).matches() ? word : null;
    }

    private static String russianStem(String word) {
        for (String end : ENDINGS) {
            if (word.endsWith(end) && word.length() - end.length() >= 3) {
                return word.substring(0, word.length() - end.length());
            }
        }
        if (word.length() >= 5 && word.endsWith("ок")
                && "бвгджзклмнпрстфхцчшщ".indexOf(word.charAt(word.length() - 3)) >= 0) {
            return word.substring(0, word.length() - 2) + "к";
        }
        return word;
    }

    private static int rank(String query, String stem, String word) {
        if (query.equals(word)) return 3;
        if (stem != null && RUSSIAN.matcher(word).matches() && stem.equals(russianStem(word))) return 2;
        if (query.length() >= 4 && word.startsWith(query) && word.length() - query.length() <= 5) return 1;
        return 0;
    }

    /** Returns stable indices in score order; equal scores retain the supplied message order. */
    public static List<Integer> rank(String query, List<String> texts) {
        String word = plainWord(query);
        if (word == null) return List.of();
        String stem = RUSSIAN.matcher(word).matches() ? russianStem(word) : null;
        // Russian stemming preserves at least three leading characters or the entire shorter word.
        String prefix = stem == null ? word : word.substring(0, Math.min(3, word.length()));
        int exact = 0;
        int n = Math.min(texts.size(), MAX_MESSAGES);
        int[] scores = new int[n];
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            String text = texts.get(i);
            if (text == null || text.isEmpty()) continue;
            String normalized = normalize(text.substring(0, Math.min(MAX_TEXT, text.length())));
            if (!normalized.contains(prefix)) continue;
            Matcher tokens = WORD.matcher(normalized);
            while (tokens.find()) {
                // A clipped token is not actually a complete word.
                if (text.length() > MAX_TEXT && tokens.end() == tokens.regionEnd()) break;
                if (tokens.end() - tokens.start() > MAX_WORD
                        || !normalized.startsWith(prefix, tokens.start())) continue;
                scores[i] = Math.max(scores[i], rank(word, stem, tokens.group()));
                if (scores[i] == 3) break;
            }
            if (scores[i] > 0) indices.add(i);
            // No later item can displace an exact match in the stable ordering.
            if (scores[i] == 3 && ++exact == MAX_RESULTS) break;
        }
        indices.sort(Comparator.comparingInt((Integer i) -> scores[i]).reversed());
        return new ArrayList<>(indices.subList(0, Math.min(indices.size(), MAX_RESULTS)));
    }
}
