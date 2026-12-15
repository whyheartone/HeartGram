package app.heartgram.chat;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Only traverses reply edges witnessed by currently visible messages in one scope. */
public final class ReplyThreadHighlight {
    public static final int MAX_ROWS = 96;

    private ReplyThreadHighlight() {}

    public record Scope(int account, long dialog, long topic) {}
    public record Row(Scope scope, int id, int replyId) {}

    public static Set<Integer> connected(Row source, List<Row> visible) {
        if (source == null || source.id <= 0 || source.replyId <= 0 || visible.size() > MAX_ROWS) return Set.of();
        Map<Integer, Row> rows = new HashMap<>();
        for (Row row : visible) {
            if (row.id > 0 && source.scope.equals(row.scope)) rows.putIfAbsent(row.id, row);
        }
        if (!source.equals(rows.get(source.id))) return Set.of();
        Map<Integer, Set<Integer>> edges = new HashMap<>();
        for (Row row : rows.values()) {
            if (row.id != row.replyId && rows.containsKey(row.replyId)) {
                edges.computeIfAbsent(row.id, unused -> new HashSet<>()).add(row.replyId);
                edges.computeIfAbsent(row.replyId, unused -> new HashSet<>()).add(row.id);
            }
        }
        Set<Integer> result = new HashSet<>();
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        queue.add(source.id);
        result.add(source.id);
        while (!queue.isEmpty()) {
            for (int neighbor : edges.getOrDefault(queue.remove(), Set.of())) {
                if (result.add(neighbor)) queue.add(neighbor);
            }
        }
        return result.size() >= 2 ? result : Set.of();
    }

    /** Long-press timing itself stays with BaseCell. After activation, no release can become a tap. */
    public static final class Gesture {
        private enum State { IDLE, CANDIDATE, ACTIVE, CONSUME }
        private State state = State.IDLE;
        private float startX, startY, slopSquared;

        public void arm(float x, float y, float slop) {
            startX = x;
            startY = y;
            slopSquared = slop * slop;
            state = State.CANDIDATE;
        }

        public boolean isCandidate() { return state == State.CANDIDATE; }
        public boolean isActive() { return state == State.ACTIVE; }
        public boolean consumesTouch() { return state == State.ACTIVE || state == State.CONSUME; }

        public boolean activate() {
            if (!isCandidate()) return false;
            state = State.ACTIVE;
            return true;
        }

        /** True if a displayed overlay must now be removed. */
        public boolean move(float x, float y) {
            float dx = x - startX, dy = y - startY;
            if (dx * dx + dy * dy <= slopSquared) return false;
            return interrupt();
        }

        public boolean interrupt() {
            if (isActive()) {
                state = State.CONSUME;
                return true;
            }
            if (isCandidate()) state = State.IDLE;
            return false;
        }

        public void reset() { state = State.IDLE; }
    }
}
