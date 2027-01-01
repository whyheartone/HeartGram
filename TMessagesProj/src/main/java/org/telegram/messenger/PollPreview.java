package org.telegram.messenger;

import org.telegram.tgnet.TLRPC;

import java.util.Arrays;

import app.exteraless.chats.ChatsConfig;

/** Read-only projection. A missing total is different from an explicit zero. */
public final class PollPreview {
    public static final PollPreview OFF = new PollPreview(-1, false);
    public static final PollPreview UNAVAILABLE = new PollPreview(-1, false);
    public final int total;
    public final boolean percentages;

    private PollPreview(int total, boolean percentages) {
        this.total = total;
        this.percentages = percentages;
    }

    // Shared across row replacements. A late network error can only mark its own attempt.
    static final class FullRefresh {
        final long hash;
        final int total;
        volatile boolean failed;

        FullRefresh(long hash, int total) {
            this.hash = hash;
            this.total = total;
        }
    }

    static FullRefresh beginRefresh(MessageObject message, TLRPC.TL_messageMediaPoll media, long requestHash, long time) {
        message.pollLastCheckTime = time;
        if (requestHash != 0 || message.getPollHash() == 0) {
            // A regular check can run while the initial request is still waiting for a connection.
            return null;
        }
        message.pollPreviewRefresh = new FullRefresh(message.getPollHash(), media.results.total_voters);
        return message.pollPreviewRefresh;
    }

    static long refreshHash(MessageObject message, TLRPC.TL_messageMediaPoll media) {
        long hash = message.getPollHash();
        if (hash == 0 || !message.pollVisibleOnScreen || media == null || media.results == null) {
            return hash;
        }
        // A normal check (e.g. before the setting was enabled) never fetched a full preview.
        FullRefresh last = message.pollPreviewRefresh;
        if (last != null && !last.failed && last.hash == hash && last.total == media.results.total_voters) {
            return hash;
        }
        // A hash from an incomplete cache entry can suppress the first response.
        PollPreview preview = resolve(message, media);
        return preview != OFF && !preview.percentages && preview.total != 0 ? 0 : hash;
    }

    public static PollPreview resolve(MessageObject message, TLRPC.TL_messageMediaPoll media) {
        if (message == null || media == null || media.poll == null || media.results == null) {
            return OFF;
        }
        var poll = media.poll;
        var results = media.results;
        if (poll.closed || (poll.hide_results_until_close && !poll.creator)) {
            return OFF;
        }
        if (message.forceShowPollResults) {
            return new PollPreview(results.total_voters, true);
        }
        ChatsConfig.ensureLoaded();
        if (!ChatsConfig.showResultsBeforeVoting.Bool() || (results.results != null && MessageObject.isVoted(media))) {
            return OFF;
        }
        int total = (results.flags & 4) != 0 || results.total_voters > 0 ? results.total_voters : -1;
        // A multi-select voter's choices overlap. Never sum them to count people.
        if (total == 0 || results.results == null || results.results.isEmpty()
                || (poll.multiple_choice && (total < 0 || results.results.size() != poll.answers.size()))) {
            return total < 0 ? UNAVAILABLE : new PollPreview(total, false);
        }
        long sum = 0;
        int max = 0;
        for (int i = 0; i < results.results.size(); i++) {
            var answer = results.results.get(i);
            boolean known = false;
            for (int j = 0; j < poll.answers.size(); j++) {
                if (Arrays.equals(answer.option, poll.answers.get(j).option)) {
                    known = true;
                    break;
                }
            }
            for (int j = 0; j < i; j++) {
                if (Arrays.equals(answer.option, results.results.get(j).option)) {
                    known = false;
                    break;
                }
            }
            if (!known || answer.voters < 0) {
                return total < 0 ? UNAVAILABLE : new PollPreview(total, false);
            }
            sum += answer.voters;
            max = Math.max(max, answer.voters);
        }
        if (total < 0) {
            if (results.results.size() != poll.answers.size() || sum <= 0 || sum > Integer.MAX_VALUE) {
                return UNAVAILABLE;
            }
            total = (int) sum;
        }
        // Ignore zero placeholders and stale vectors after a total-only update.
        boolean valid = poll.multiple_choice ? max <= total && sum >= total : sum == total;
        return new PollPreview(total, valid);
    }
}
