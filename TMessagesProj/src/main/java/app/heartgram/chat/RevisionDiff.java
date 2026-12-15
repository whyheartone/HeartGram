package app.heartgram.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure, bounded word diff; never stores messages or compares unrelated revisions. */
public final class RevisionDiff {
    public static final int SAME = 0, REMOVE = -1, ADD = 1;
    private static final int MAX_TOKENS = 512;
    private static final Pattern TOKENS = Pattern.compile("[\\p{L}\\p{N}\\p{M}_]+|\\s+|[^\\p{L}\\p{N}\\p{M}_\\s]+");

    public static final class Part {
        public final int kind;
        public final String text;

        private Part(int kind, String text) {
            this.kind = kind;
            this.text = text;
        }
    }

    private RevisionDiff() {}

    private static List<String> tokens(String text) {
        ArrayList<String> result = new ArrayList<>();
        Matcher m = TOKENS.matcher(text);
        while (m.find()) {
            if (result.size() == MAX_TOKENS) return null;
            result.add(m.group());
        }
        return result;
    }

    public static List<Part> compare(String before, String after) {
        ArrayList<Part> out = new ArrayList<>();
        if (before == null) before = "";
        if (after == null) after = "";
        if (before.equals(after)) {
            if (!before.isEmpty()) out.add(new Part(SAME, before));
            return out;
        }
        List<String> a = tokens(before), b = tokens(after);
        if (a == null || b == null) {
            // Huge edits: show complete before/after rather than an unbounded
            // quadratic matrix, a cut emoji, or a misleading partial diff.
            if (!before.isEmpty()) out.add(new Part(REMOVE, before));
            if (!after.isEmpty()) out.add(new Part(ADD, after));
            return out;
        }
        int n = a.size(), m = b.size();
        short[][] common = new short[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                common[i][j] = (short) (a.get(i).equals(b.get(j)) ? 1 + common[i + 1][j + 1]
                        : Math.max(common[i + 1][j], common[i][j + 1]));
            }
        }
        int i = 0, j = 0, kind = SAME;
        StringBuilder part = new StringBuilder();
        while (i < n || j < m) {
            int next;
            String token;
            if (i < n && j < m && a.get(i).equals(b.get(j))) {
                next = SAME;
                token = a.get(i++);
                j++;
            } else if (j == m || i < n && common[i + 1][j] >= common[i][j + 1]) {
                next = REMOVE;
                token = a.get(i++);
            } else {
                next = ADD;
                token = b.get(j++);
            }
            if (next != kind && part.length() != 0) {
                out.add(new Part(kind, part.toString()));
                part.setLength(0);
            }
            kind = next;
            part.append(token);
        }
        if (part.length() != 0) out.add(new Part(kind, part.toString()));
        return out;
    }
}
