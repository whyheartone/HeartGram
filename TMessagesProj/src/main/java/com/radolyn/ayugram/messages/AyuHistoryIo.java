package com.radolyn.ayugram.messages;

import org.telegram.messenger.FileLog;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Order local history writes, exports and clears without stalling Telegram's global queue. */
public final class AyuHistoryIo {
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(
            0, 1, 45, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
            task -> new Thread(task, "AyuHistoryIo"));

    private AyuHistoryIo() {}

    public static void post(Runnable action) {
        WORKER.execute(() -> {
            try {
                action.run();
            } catch (RuntimeException e) {
                FileLog.e("AyuHistoryIo", e);
            }
        });
    }
}
