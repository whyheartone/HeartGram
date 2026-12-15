package app.heartgram.player;

/** Process-local monotonic timer. Nothing is restored after playback/process teardown. */
public final class PlaybackDeadline {
    private int account = -1;
    private long deadline;

    public boolean start(int account, int minutes, long now) {
        if (account < 0 || minutes < 1 || minutes > 120) return false;
        this.account = account;
        deadline = now + minutes * 60_000L;
        return true;
    }

    public int account() { return account; }

    public long remaining(long now) {
        return account < 0 ? 0 : Math.max(0, deadline - now);
    }

    public boolean expired(long now) {
        return account >= 0 && now >= deadline;
    }

    public void clear() {
        account = -1;
        deadline = 0;
    }
}
