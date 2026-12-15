"""Host coverage for the iOS-like chat overflow; actual rendering needs Android."""
from pathlib import Path

from test_hg4_visuals import run_fixture

UI = Path(__file__).resolve().parents[1] / "TMessagesProj/src/main/java/org/telegram/ui"


def test_ios_header_roles_and_native_fallbacks():
    chat = (UI / "ChatActivity.java").read_text()
    avatar = (UI / "Components/ChatAvatarContainer.java").read_text()
    sheet = (UI / "Components/ChatAttachAlert.java").read_text()

    overflow = chat.split("final boolean centeredHeader = isTitleCentered();", 1)[1].split(
        "if (currentUser != null && currentUser.self", 1
    )[0]
    assert "? menu.addItem(chat_menu_options, R.drawable.ic_ab_other, themeDelegate)" in overflow
    assert ": menu.addItem(chat_menu_options, otherIcon)" in overflow
    for operation in ("setVisibility(View.VISIBLE)", "setAlpha(1f)", "setEnabled(true)", "setClickable(true)"):
        assert "headerItem." + operation in overflow
    assert "actionBar.setIndependentMenuAnchor(headerItem)" in overflow
    assert "showCenteredHeaderAttachment() ? View.VISIBLE : View.GONE" in overflow
    assert "else if (id == chat_menu_centered_attach)" in chat and "openAttachMenu();" in chat

    avatar_click = chat.split("protected boolean onAvatarClick()", 1)[1].split(
        "protected boolean isCentered()", 1
    )[0]
    assert "if (isTitleCentered())" in avatar_click and "return false;" in avatar_click
    assert "headerItem.performClick" not in avatar_click and "attachItem.createView" not in avatar_click
    assert "avatarOptionsMenuItem" not in avatar
    assert "if (!onAvatarClick())" in avatar and "openProfile(true);" in avatar

    # Only the chat header changed. Its attachment sheet retains the bare three-dot control.
    assert "setUnbackedLeadingMenuItem(headerMoreItem)" in sheet
    assert "openMenu(headerMoreItem, selectedMenuItem)" in sheet


def test_overflow_anchor_geometry_and_tight_title_room(tmp_path):
    bar = (UI / "ActionBar/ActionBar.java").read_text()
    avatar = (UI / "Components/ChatAvatarContainer.java").read_text()
    anchor = bar.split("public boolean getMenuItemGlassRect", 1)[1].split("\n    }", 1)[0] + "\n    }"
    title = avatar.split("private static int titleRoom", 1)[1].split("\n    }", 1)[0] + "\n    }"
    run_fixture(tmp_path, '''
class Fixture {
    static int dp(int x) { return x; }
    static class View {
        float x; int width;
        float getX() { return x; } int getWidth() { return width; }
    }
    static class ActionBarMenuItem extends View {
        View owner; View getParent() { return owner; }
    }
    static class RectF {
        float left, top, right, bottom;
        void set(float l,float t,float r,float b) {left=l;top=t;right=r;bottom=b;}
        void set(RectF r) {set(r.left,r.top,r.right,r.bottom);}
        void inset(float x,float y) {left+=x;right-=x;top+=y;bottom-=y;}
        boolean isEmpty() { return right<=left; }
    }
    static class Glass {
        RectF bounds = new RectF();
        RectF getBounds() { return bounds; }
    }
    final View menu = new View();
    final Glass glassDrawableMenu = new Glass();
    boolean doNotDrawGlassMenu, glassOnlyBack;
    float searchFactor;
    int extraHeight;
    ActionBarMenuItem independentMenuAnchor;
    int getHeight() { return 64; }
    int getCurrentActionBarHeight() { return 48; }
    float getActionModeFactor() { return 0; }
    public boolean getMenuItemGlassRect ANCHOR
    private static int titleRoom ROOM
    public static void main(String[] args) {
        Fixture f = new Fixture();
        var output = new RectF();
        var button = new ActionBarMenuItem();
        button.owner=f.menu; button.width=48;
        // The native menu supplies physical coordinates; locale never substitutes a presumed screen edge.
        for(int[] layout : new int[][]{{320,272,0},{480,404,28},{320,0,6},{240,190,2}}) {
            f.menu.x=layout[1]; button.x=layout[2];
            f.glassDrawableMenu.bounds.set(f.menu.x-46,0,f.menu.x+48,64);
            f.independentMenuAnchor=null;
            assert f.getMenuItemGlassRect(button,output);
            assert output.left==f.menu.x-40;
            f.independentMenuAnchor=button;
            assert !f.getMenuItemGlassRect(button,output);
            float center=layout[1]+layout[2]+24;
            assert output.left==center-23 && output.right==center+23;
            assert output.right<=layout[0]+5;
            assert titleRoom(layout[0],48,10,70)==Math.max(0,layout[0]-128);
        }
        assert titleRoom(320,0,0,70)==250;
        assert titleRoom(110,48,10,70)==0;
    }
}
'''.replace(" ANCHOR", anchor).replace(" ROOM", title))
    overlay = (UI / "ActionBar/SimpleActionBarMenuOverlay.java").read_text()
    assert "startFromPill = bar.getMenuItemGlassRect(item, startRect)" in overlay
    assert "if (!noBacking && !startFromPill && item != null)" in overlay
    assert "wasItem.getIconView().setAlpha(1f)" in overlay
