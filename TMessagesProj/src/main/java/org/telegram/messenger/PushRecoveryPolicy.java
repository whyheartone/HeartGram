package org.telegram.messenger;

/** Pure decisions used by the stage queue. Account slots can be reused after logout. */
final class PushRecoveryPolicy {
    private final long[] users;
    private final long[] lastAttempt;

    PushRecoveryPolicy(int accounts) {
        users = new long[accounts];
        lastAttempt = new long[accounts];
    }

    boolean begin(int slot, long userId, long now, String source, long retrySince, long lastSuccess) {
        if (userId <= 0 || (retrySince >= 0 && lastSuccess >= retrySince)) {
            return false;
        }
        long interval = "service".equals(source) || "alarm".equals(source) ? 120_000L : 2_000L;
        if (users[slot] == userId && now - lastAttempt[slot] < interval) {
            return false;
        }
        users[slot] = userId;
        lastAttempt[slot] = now;
        return true;
    }

    // Some legacy notifications omit user_id. Never guess based on the visible tab:
    // account-specific read/delete actions must not cross accounts.
    static int recipient(Object rawId, long[] activeUsers) {
        long userId = 0;
        if (rawId != null) {
            if (!(rawId instanceof Long || rawId instanceof Integer || rawId instanceof String)) {
                return -1;
            }
            try {
                userId = Long.parseLong(rawId.toString());
            } catch (NumberFormatException ignored) {
                return -1;
            }
            if (userId <= 0) return -1;
        }
        int match = -1;
        for (int i = 0; i < activeUsers.length; i++) {
            if (activeUsers[i] > 0 && (rawId == null || activeUsers[i] == userId)) {
                if (match >= 0) return -1;
                match = i;
            }
        }
        return match;
    }
}
