"""Host-side production gesture, scope and visible reply-component tests."""
from pathlib import Path
import subprocess

SRC = Path("TMessagesProj/src/main/java")
CELL = SRC / "org/telegram/ui/Cells/ChatMessageCell.java"
GRAPH = SRC / "app/heartgram/chat/ReplyThreadHighlight.java"


def test_reply_thread_behavior(tmp_path):
    cell = CELL.read_text()
    scope = cell[cell.index("    private static ReplyThreadHighlight.Row replyThreadRow("):
                 cell.index("    private boolean isHeartGramReplyStripe(")]
    runner = tmp_path / "ReplyThread.java"
    runner.write_text(r"""
import java.util.*;
import app.heartgram.chat.ReplyThreadHighlight;
class ReplyThread {
    static class TLRPC {
        static class TL_message {
            MessageReplyHeader reply_to;
            Object fwd_from;
            boolean noforwards;
            int ttl_period;
            Media media=new Media();
        }
        static class Media {int ttl_seconds;}
        static class MessageReplyHeader {
            boolean forum_topic, reply_to_scheduled, reply_to_ephemeral;
            int reply_to_msg_id, reply_to_top_id;
            Object reply_from;
            Long reply_to_peer_id;
        }
        static class TL_messageReplyHeader extends MessageReplyHeader {}
        static class TL_messageReplyStoryHeader extends MessageReplyHeader {}
    }
    static class DialogObject {
        static long getPeerDialogId(Long peer){return peer;}
        static boolean isEncryptedDialog(long did){return did==-9;}
    }
    static class MessageObject {
        static int next=1;
        public int currentAccount=0;
        public int id=next++;
        public long dialog=-42, topic=5;
        public boolean preview, scheduled, deleted, ephemeral, secret, story, replyStory;
        TLRPC.TL_message messageOwner=new TLRPC.TL_message();
        long getDialogId(){return dialog;}
        long getTopicId(){return topic;}
        int getId(){return id;}
        boolean isAyuDeleted(){return false;}
        boolean isEphemeral(){return ephemeral;}
        boolean isSecretMedia(){return secret;}
        boolean isStory(){return story;}
        boolean isReplyToStory(){return replyStory;}
        TLRPC.MessageReplyHeader reply(int id){
            var header=new TLRPC.TL_messageReplyHeader();
            messageOwner.reply_to=header;header.reply_to_msg_id=id;return header;
        }
    }
    SCOPE_PRODUCTION
    static void ensure(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args) {
        var root=new MessageObject();
        var anchor=new MessageObject(); anchor.reply(root.id);
        var child=new MessageObject(); child.reply(anchor.id);
        var sibling=new MessageObject(); sibling.reply(root.id);
        var unrelated=new MessageObject();
        var wrongTopic=new MessageObject(); wrongTopic.topic=6;wrongTopic.reply(root.id);
        var wrongChat=new MessageObject(); wrongChat.dialog=-43;wrongChat.reply(root.id);
        var wrongAccount=new MessageObject(); wrongAccount.currentAccount=1;wrongAccount.reply(root.id);
        var models=List.of(root,anchor,child,sibling,unrelated,wrongTopic,wrongChat,wrongAccount)
            .stream().map(ReplyThread::replyThreadRow).toList();
        var source=replyThreadRow(anchor);
        ensure(ReplyThreadHighlight.connected(source,models).equals(Set.of(root.id,anchor.id,child.id,sibling.id)));
        // A shared reply ID not present locally does not prove a connection.
        ensure(ReplyThreadHighlight.connected(source,List.of(source,replyThreadRow(sibling))).isEmpty());
        ensure(ReplyThreadHighlight.connected(source,List.of(source,replyThreadRow(child))).equals(Set.of(anchor.id,child.id)));
        ensure(ReplyThreadHighlight.connected(source,Collections.nCopies(97,source)).isEmpty());
        var cross=new MessageObject(); cross.reply(root.id).reply_to_peer_id=-44L;
        ensure(replyThreadRow(cross)==null);
        cross.messageOwner.reply_to.reply_to_peer_id=cross.dialog;
        ensure(replyThreadRow(cross)!=null);
        var forwarded=new MessageObject();forwarded.messageOwner.fwd_from=new Object();
        ensure(replyThreadRow(forwarded)==null);
        var story=new MessageObject();story.messageOwner.reply_to=new TLRPC.TL_messageReplyStoryHeader();
        ensure(replyThreadRow(story)==null);
        var ephemeral=new MessageObject();ephemeral.ephemeral=true;
        ensure(replyThreadRow(ephemeral)==null);
        var protectedOne=new MessageObject();protectedOne.messageOwner.noforwards=true;
        ensure(replyThreadRow(protectedOne)==null);
        var routing=new MessageObject();var header=routing.reply(root.id);
        header.forum_topic=true;header.reply_to_top_id=root.id;
        ensure(replyThreadRow(routing).replyId()==0);
        var gesture=new ReplyThreadHighlight.Gesture();
        ensure(!gesture.activate());
        gesture.arm(10,10,6);
        ensure(gesture.isCandidate() && !gesture.consumesTouch()); // Tap still goes through.
        gesture.reset();
        ensure(!gesture.activate()); // Release/recycle cannot leave pending activation.
        gesture.arm(10,10,6);
        ensure(!gesture.move(17,10) && !gesture.activate()); // Drag before system timeout.
        gesture.arm(10,10,6);
        ensure(!gesture.move(12,11) && gesture.activate());
        ensure(gesture.isActive() && gesture.consumesTouch());
        ensure(gesture.move(20,10) && !gesture.isActive() && gesture.consumesTouch());
        gesture.reset();
        ensure(!gesture.consumesTouch());
        gesture.arm(10,10,6);
        ensure(gesture.activate() && gesture.interrupt()); // Additional finger or target disappearance.
        ensure(!gesture.isActive() && gesture.consumesTouch());
        gesture.reset();
        ensure(!gesture.consumesTouch() && !gesture.isCandidate());
    }
}
""".replace("SCOPE_PRODUCTION", scope))
    subprocess.run(["javac", "-d", str(tmp_path), str(GRAPH), str(runner)], check=True)
    subprocess.run(["java", "-cp", str(tmp_path), "ReplyThread"], check=True)


def test_reply_thread_integration_wiring():
    cell = CELL.read_text()
    assert "if (startHeartGramReplyThread()) return false;" in cell
    assert "if (stripe) replyThreadGesture.arm(" in cell
    stripe = cell[cell.index("    private boolean isHeartGramReplyStripe("):cell.index("    private boolean startHeartGramReplyThread(")]
    assert "needDrawReplyBackground" not in stripe
    assert "!heartGramReplyStripeDrawn" in stripe
    assert "if (!drawingToBitmap) heartGramReplyStripeDrawn = needDrawReplyBackground;" in cell
    assert "private void detachHeartGramReplyThread() {\n        heartGramReplyStripeDrawn = false;" in cell
    assert "detachHeartGramReplyThread();\n        super.onDetachedFromWindow();" in cell
    assert "if (currentMessageObject != messageObject) detachHeartGramReplyThread();" in cell
    assert "replyAction == MotionEvent.ACTION_UP || replyAction == MotionEvent.ACTION_CANCEL" in cell
    assert "AndroidUtilities.isAccessibilityScreenReaderEnabled()" in cell
    overlay = cell[cell.index("public static void drawHeartGramReplyThread("):cell.index("private static float replyThreadCenterY(")]
    assert "HeartGramPrefs.reduceHeavyEffects()" in overlay
    assert ".setAlpha(" not in overlay.replace("paint.setAlpha(", "")
    assert "saveLayer" not in overlay and "postInvalidate" not in overlay
    chat = (SRC / "org/telegram/ui/ChatActivity.java").read_text()
    assert "ChatMessageCell.drawHeartGramReplyThread(this, canvas);" in chat
