"""Supporter badge navigation and the donation button."""

from test_hg4_websupport import SUPPORT, run_java


def test_plain_foreign_supporter_opens_instructions_once(tmp_path):
    source = (SUPPORT / "HeartGramBadgeSheet.java").read_text("utf-8")
    route = source[source.index("static boolean opensSupport("):]
    badge = (SUPPORT / "HeartGramBadges.java").read_text("utf-8").split("public static boolean openBadge(", 1)[1]
    assert badge.index("info.fixedSupporter()") < badge.index("HeartGramBadgeSheet.opensSupport(") < badge.index("AnimatedEmojiDrawable.findDocument(")
    registry = (SUPPORT / "HeartGramBadges.java").read_text("utf-8")
    info = registry[registry.index("public static final class Info {"):].split("static String substitute(", 1)[0]
    route = route.split("Theme.ResourcesProvider provider =", 1)[0]
    # Execute the real dispatch path, stopping where normal badge construction starts.
    run_java(tmp_path, [], {}, """
        import java.util.List;
        class Route {
            static class Activity {}
            static class TLObject {}
            static class TLRPC {
                static class User extends TLObject { long id; User(long id) { this.id = id; } }
            }
            static class BaseFragment {
                Activity getParentActivity() { return new Activity(); }
                BaseFragment getUserConfig() { return this; }
                long getClientUserId() { return 7; }
            }
            static class TextUtils {
                static boolean isEmpty(String s) { return s == null || s.isEmpty(); }
            }
            static class HeartGramBadges {
                """ + info + """
                static Info current = new Info();
                static long doc = 5319000000000000001L;
                static List<String[]> actions = List.<String[]>of(new String[]{"link", "https://example.org"});
                static Info infoFor(TLObject peer) { return current; }
                static long documentFor(TLObject peer) { return doc; }
                static List<String[]> buttonsFor(TLObject peer, Info info) { return actions; }
            }
            static class HeartGramSupportSheet {
                static int calls;
                static void show(BaseFragment f, boolean cool, long document, boolean canEdit,
                                 int number, List<String[]> buttons, boolean fixed) {
                    if (fixed != HeartGramBadges.current.fixedSupporter()) throw new AssertionError();
                    if (cool || canEdit || document != HeartGramBadges.doc || number != 23
                            || buttons != HeartGramBadges.actions) throw new AssertionError();
                    calls++;
                }
            }
                """ + route + """
                return false;
            }
            static void check(long id, String kind, String text, boolean direct) {
                HeartGramBadges.current.kind = kind;
                HeartGramBadges.current.text = text;
                HeartGramSupportSheet.calls = 0;
                if (show(new BaseFragment(), new TLRPC.User(id)) != direct ||
                        HeartGramSupportSheet.calls != (direct ? 1 : 0)) throw new AssertionError(kind);
            }
            public static void main(String[] args) {
                var info = HeartGramBadges.current;
                info.number = 23;
                check(8, "supporter", null, true);
                if (info.fixedSupporter() || !info.canOfferEdit()) throw new AssertionError();
                info.selfEdit = false;
                check(8, "supporter", null, true);
                if (!info.fixedSupporter() || info.canOfferEdit()) throw new AssertionError();
                check(8, "developer", "", false);
                if (info.fixedSupporter() || !info.canOfferEdit()) throw new AssertionError();
                info.selfEdit = true;
                check(8, "supporter", "", true);
                if (info.fixedSupporter() || !info.canOfferEdit()) throw new AssertionError();
                check(7, "supporter", "", false);
                check(8, "supporter", "caption", false);
                check(8, "developer", "", false);
                check(8, "client", "", false);
                check(8, "official", "", false);
                HeartGramBadges.doc = 0;
                check(8, "supporter", "", false);
            }
        }
    """, "Route")


def test_support_cta_has_a_full_height_selector_and_keeps_badge_actions():
    source = (SUPPORT / "HeartGramSupportSheet.java").read_text("utf-8")
    assert "HeartGramBadgeSheet.addNumber(root, badgeNumber," in source
    assert "HeartGramBadgeSheet.addButtons(root, sheet, badgeButtons)" in source
    assert "close.setBackground(Theme.createSimpleSelectorRoundRectDrawable((buttonHeight + 1) / 2," in source
    assert "new LinearLayout.LayoutParams(-1, buttonHeight)" in source
