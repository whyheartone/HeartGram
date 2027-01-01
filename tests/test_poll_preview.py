"""Exercise the Android preview and refresh policy with synthetic Telegram poll data."""
from test_hg4_websupport import JAVA, run_java


def test_channel_poll_before_voting(tmp_path):
    run_java(tmp_path, [JAVA / "org/telegram/messenger/PollPreview.java"], {
        "org.telegram.tgnet.TLRPC": """
            import java.util.ArrayList;
            public class TLRPC {
                public static class Answer {
                    public byte[] option;
                    public int voters;
                    public Answer(int key, int count) { option = new byte[]{(byte)key}; voters = count; }
                }
                public static class TL_messageMediaPoll {
                    public TL_messageMediaPoll poll = this;
                    public Results results = new Results();
                    public ArrayList<Answer> answers = new ArrayList<>();
                    public boolean closed, creator, hide_results_until_close, multiple_choice, public_voters;
                }
                public static class Results {
                    public int flags, total_voters;
                    public ArrayList<Answer> results = new ArrayList<>();
                }
            }
        """,
        "app.exteraless.chats.ChatsConfig": """
            public class ChatsConfig {
                public static void ensureLoaded() {}
                public static ChatsConfig showResultsBeforeVoting = new ChatsConfig();
                public boolean enabled = true;
                public boolean Bool() { return enabled; }
            }
        """,
        "org.telegram.messenger.MessageObject": """
            public class MessageObject {
                boolean forceShowPollResults, pollVisibleOnScreen = true;
                long pollLastCheckTime;
                PollPreview.FullRefresh pollPreviewRefresh;
                static boolean voted;
                static boolean isVoted(org.telegram.tgnet.TLRPC.TL_messageMediaPoll m) { return voted; }
                long hash = 73;
                long getPollHash() { return hash; }
            }
        """,
    }, """
        import app.exteraless.chats.ChatsConfig;
        import org.telegram.tgnet.TLRPC.*;
        public class PreviewCheck {
            static MessageObject message = new MessageObject();
            static TL_messageMediaPoll poll = new TL_messageMediaPoll();
            static void check(boolean ok) { if (!ok) throw new AssertionError(); }
            static void expect(int total, boolean percentages, long hash) {
                PollPreview p = PollPreview.resolve(message, poll);
                check(p != PollPreview.OFF && p.total == total && p.percentages == percentages);
                check(PollPreview.refreshHash(message, poll) == hash);
            }
            static void off() {
                check(PollPreview.resolve(message, poll) == PollPreview.OFF);
                check(PollPreview.refreshHash(message, poll) == 73);
            }
            static PollPreview.FullRefresh start(long time, long expectedHash) {
                long hash = PollPreview.refreshHash(message, poll);
                check(hash == expectedHash);
                return PollPreview.beginRefresh(message, poll, hash, time);
            }
            static void checkFailedRefresh() {
                var first = start(5000, 0);
                expect(-1, false, 73);  // Request in flight.
                check(start(35000, 73) == null);  // Still offline after one interval.
                first.failed = true;
                check(message.pollLastCheckTime == 35000);
                expect(-1, false, 0);
                message.pollVisibleOnScreen = false;
                expect(-1, false, 73);
                message.pollVisibleOnScreen = true;
                poll.hide_results_until_close = true;
                off();
                poll.hide_results_until_close = false;
                poll.results.flags = 4;
                expect(0, false, 73);
                poll.results.flags = 0;
                var retry = start(65000, 0);
                check(retry != null && retry != first);
                expect(-1, false, 73);  // Success, even if counts are still unavailable.
                check(start(95000, 73) == null);
                expect(-1, false, 73);
                message = new MessageObject();
            }
            public static void main(String[] args) {
                poll.answers.add(new Answer(0,0));
                poll.answers.add(new Answer(1,0));
                Results r = poll.results;
                checkFailedRefresh();
                expect(-1,false,0);
                ChatsConfig.showResultsBeforeVoting.enabled = false;
                check(start(5000, 73) == null);
                ChatsConfig.showResultsBeforeVoting.enabled = true;
                expect(-1,false,0);
                start(10000, 0);
                expect(-1,false,73);
                message.hash = 74;
                expect(-1,false,0);
                start(40000, 0);
                r.total_voters = 10;
                expect(10,false,0);
                start(70000, 0);
                expect(10,false,74);
                r.total_voters = 0;
                message = new MessageObject();
                message.pollVisibleOnScreen = false;
                expect(-1,false,73);
                message.pollVisibleOnScreen = true;
                r.flags = 4;
                expect(0,false,73);
                r.total_voters = 10;
                expect(10,false,0);
                r.flags |= 2;
                r.results.add(new Answer(1,0));
                r.results.add(new Answer(0,0));
                expect(10,false,0);
                r.results.get(0).voters = 7;
                r.results.get(1).voters = 3;
                expect(10,true,73);
                r.total_voters = 11;
                expect(11,false,0);
                r.flags = 2;
                r.total_voters = 0;
                expect(10,true,73);
                check(r.total_voters == 0 && r.flags == 2);
                r.results.remove(1);
                expect(-1,false,0);
                r.results.add(new Answer(1,3));
                expect(-1,false,0);
                r.results.set(1,new Answer(9,3));
                expect(-1,false,0);
                r.results.set(1,new Answer(0,3));
                poll.multiple_choice = true;
                expect(-1,false,0);
                r.flags |= 4;
                r.total_voters = 8;
                expect(8,true,73);
                poll.public_voters = true;
                expect(8,true,73);
                poll.closed = true;
                off();
                poll.closed = false;
                MessageObject.voted = true;
                off();
                MessageObject.voted = false;
                poll.hide_results_until_close = true;
                off();
                poll.creator = true;
                expect(8,true,73);
                ChatsConfig.showResultsBeforeVoting.enabled = false;
                off();
                message.forceShowPollResults = true;
                expect(8,true,73);
            }
        }
    """, "org.telegram.messenger.PreviewCheck")
