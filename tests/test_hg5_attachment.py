"""Attachment overflow layout and original strip regression checks."""
from pathlib import Path

from test_hg4_visuals import run_fixture

JAVA = Path(__file__).resolve().parents[1] / "TMessagesProj/src/main/java"
MENU = JAVA / "org/telegram/ui/ActionBar/SimpleActionBarMenu.java"
BAR = MENU.with_name("SimpleActionBar.java")
ALERT = JAVA / "org/telegram/ui/Components/ChatAttachAlert.java"
CHAT = JAVA / "org/telegram/ui/ChatActivity.java"


def test_attachment_overflow_does_not_contribute_glass(tmp_path):
    menu = MENU.read_text()
    bar = BAR.read_text()
    width = menu.split("    float getPillWidthWithout", 1)[1].split("\n    }", 1)[0] + "\n    }"
    has_glass = bar.split("    public boolean hasGlassUnderMenu", 1)[1].split("\n    }", 1)[0] + "\n    }"
    run_fixture(tmp_path, '''
import java.util.ArrayList;
class Fixture {
    @interface Nullable {}
    static class View {}
    static class ActionBarMenuItem extends View {}
    static class Slot {
        View view;
        Slot(View view) { this.view=view; }
    }
    static class ListAnimator<T> extends ArrayList<ListAnimator.Entry<T>> {
        static class Entry<T> {
            T item; float visibility;
            Entry(T item,float visibility) { this.item=item; this.visibility=visibility; }
            float getVisibility() { return visibility; }
        }
        float width;
        ListAnimator<T> getMetadata() { return this; }
        float getTotalWidth() { return width; }
    }
    final ListAnimator<Slot> listAnimator = new ListAnimator<>();
    static int dp(int value) { return value; }
    static int getSlotWidth(View view) { return 38; }
    ActionBarMenuItem unbackedLeadingMenuItem;
    Object glassTitle = new Object();
    float getPillWidthWithout WIDTH
    public boolean hasGlassUnderMenu HAS_GLASS
    void state(View front, float frontVisibility, View neighbor, float neighborVisibility) {
        listAnimator.clear();
        listAnimator.width = 38 * (frontVisibility + neighborVisibility);
        listAnimator.add(new ListAnimator.Entry<>(new Slot(front),frontVisibility));
        listAnimator.add(new ListAnimator.Entry<>(new Slot(neighbor),neighborVisibility));
    }
    public static void main(String[] args) {
        Fixture f = new Fixture();
        var more = f.unbackedLeadingMenuItem = new ActionBarMenuItem();
        var motion = new ActionBarMenuItem();
        f.state(more,1f,motion,0f);
        assert f.getPillWidthWithout(more)==0f && !f.hasGlassUnderMenu(more);
        f.state(more,1f,motion,1f);
        assert f.getPillWidthWithout(more)==46f && f.hasGlassUnderMenu(motion);
        f.state(more,0f,motion,1f);
        assert f.getPillWidthWithout(more)==46f;
        f.state(more,0f,motion,0f);
        assert f.getPillWidthWithout(more)==0f;
        f.state(more,1f,motion,.5f);
        assert f.getPillWidthWithout(more)==23f;
        assert f.hasGlassUnderMenu(null) : "title glass is independent";
        f.unbackedLeadingMenuItem=null;
        assert f.hasGlassUnderMenu(more) : "other action bars retain their native defaults";
    }
}
'''.replace(" WIDTH", width).replace(" HAS_GLASS", has_glass))
    alert = ALERT.read_text()
    assert alert.count("setUnbackedLeadingMenuItem(") == 1
    assert "setUnbackedLeadingMenuItem(headerMoreItem)" in alert
    assert "simpleActionBar.openMenu(headerMoreItem, selectedMenuItem)" in alert
    assert "headerMoreItem.setShown(spec.more, animated)" in alert
    assert "&& (photosEnabled || videosEnabled)" in alert.split("spec.more =", 1)[1].split(";", 1)[0]
    assert "computeDrawnMenuPill(occlusionRect)" in bar
    assert "item != unbackedLeadingMenuItem && item.getParent() == menu" in bar


def test_native_strip_remains_direct_with_permission_guards():
    source = ALERT.read_text()
    chat = CHAT.read_text()
    assert "showQuickAttachmentGrid" not in chat
    assert "QuickAttachment" not in source
    handler = source.split("buttonsRecyclerView.setOnItemClickListener((view, position) ->", 1)[1].split("buttonsRecyclerView.setOnItemLongClickListener", 1)[0]
    assert handler.index("READ_MEDIA_AUDIO") < handler.index("openAudioLayout(true)")
    assert handler.index("READ_MEDIA_IMAGES") < handler.index("openDocumentsLayout(true)")
    assert handler.index("READ_CONTACTS") < handler.index("openContactsLayout()")
    assert "READ_MEDIA_AUDIO" in handler and "READ_EXTERNAL_STORAGE" in handler
    assert "READ_MEDIA_IMAGES" in handler and "READ_MEDIA_VIDEO" in handler
    assert "showBotLayout(" in source
