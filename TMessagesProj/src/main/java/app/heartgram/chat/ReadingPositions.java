package app.heartgram.chat;

import java.util.List;

/**
 * Per-fragment navigation state. No text, media, MessageObjects, persisted IDs,
 * preference keys or remote pins. All state belongs to the UI thread.
 */
public final class ReadingPositions {
    public record Scope(int account, long user, long chat, long thread, int generation) {}
    public record Mark(Scope scope, long dialog, int message, int top) {
        public boolean matches(Scope current) {
            return current != null && current.user() != 0 && current.equals(scope) && dialog != 0 && message > 0;
        }
        private boolean deleted(long source, List<Integer> ids) {
            return dialog == source && ids.contains(message);
        }
    }

    /** A normal jump has only an origin, undo only a target, a swap both. */
    public record Move(int request, Mark origin, Mark target) {
        public boolean restores() { return target != null; }
        public boolean swaps() { return target != null && origin != null; }
    }

    private Move pending;
    private Mark second;
    private Mark undo;

    public Mark second(Scope scope) {
        return second != null && second.matches(scope) ? second : null;
    }

    public void remember(Mark point) { second = point; }

    public void forget(Mark expected) {
        if (second == expected) second = null;
    }

    public boolean canUndo(Mark expected) { return expected != null && undo == expected; }

    public Move begin(int request, Mark origin, Mark target) {
        undo = null;
        return pending = new Move(request, origin, target);
    }

    public Move request(int query) {
        return pending != null && pending.request() == query ? pending : null;
    }

    public void retry(int oldQuery, int newQuery) {
        if (request(oldQuery) != null) pending = new Move(newQuery, pending.origin(), pending.target());
    }

    /** Called only after native scrolling has accepted the target. Stale callbacks cannot publish a swap. */
    public Mark arrived(Move move, Scope now, long source, int id) {
        if (move == null || move != pending) return null;
        pending = null;
        if (move.restores() && (!move.target().matches(now) || move.target().dialog() != source
                || move.target().message() != id)) return null;
        if (move.origin() == null || !move.origin().matches(now)) return null;
        if (!move.restores()) return undo = move.origin();
        if (second != move.target()) return null;
        return second = move.origin();
    }

    public Move cancel() {
        Move previous = pending;
        pending = null;
        undo = null;
        return previous;
    }

    public Move deleted(long source, List<Integer> ids) {
        if (second != null && second.deleted(source, ids)) second = null;
        if (undo != null && undo.deleted(source, ids)) undo = null;
        if (pending != null && (pending.origin() != null && pending.origin().deleted(source, ids)
                || pending.target() != null && pending.target().deleted(source, ids))) return cancel();
        return null;
    }

    public void clear() {
        cancel();
        second = null;
    }
}
