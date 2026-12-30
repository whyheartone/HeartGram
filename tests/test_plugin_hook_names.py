"""Check the names used to dispatch incoming Telegram events to existing plugins."""

from test_hg4_websupport import JAVA, run_java


def test_plugin_hook_names(tmp_path):
    source = (JAVA / "app/exteraless/plugins/PluginsController.java").read_text("utf8")
    start = source.index("private static final ConcurrentHashMap<Class<?>, String> HOOK_NAMES")
    names = source[start:source.index("    /**", start)]
    run_java(tmp_path, [], {}, """
    import java.util.concurrent.ConcurrentHashMap;
    class PluginHookNames {
    """ + names + """
        static class TLGen_Update_updateNewMessage {}
        static class TLGen_Update_updateNewChannelMessage {}
        static class TLGen_Update_updateMessageID {}
        static class TLGen_Update_updateBotStopped {}
        static class TLGen_Updates_updateShort {}
        static class TLGen_Updates_updateShortChatMessage {}
        static class TLGen_Updates_updateShortMessage {}
        static class TLGen_Updates_updateShortSentMessage {}
        static class TLGen_Updates_updates {}
        static class TLGen_Updates_updatesCombined {}
        static class TLGen_Updates_updatesTooLong {}
        static class TLMethod_updates_getDifference {}
        static class TLGen_updates_State {}
        static class TL_messages_sendMessage {}

        static void expect(Object event, String expected) {
            String actual = hookName(event);
            if (!expected.equals(actual) || !expected.equals(hookName(event))) {
                throw new AssertionError(event.getClass().getSimpleName() + " -> " + actual);
            }
        }

        public static void main(String[] args) {
            expect(new TLGen_Update_updateNewMessage(), "TL_updateNewMessage");
            expect(new TLGen_Update_updateNewChannelMessage(), "TL_updateNewChannelMessage");
            expect(new TLGen_Update_updateMessageID(), "TL_updateMessageID");
            expect(new TLGen_Update_updateBotStopped(), "TL_updateBotStopped");
            expect(new TLGen_Updates_updateShort(), "TL_updateShort");
            expect(new TLGen_Updates_updateShortChatMessage(), "TL_updateShortChatMessage");
            expect(new TLGen_Updates_updateShortMessage(), "TL_updateShortMessage");
            expect(new TLGen_Updates_updateShortSentMessage(), "TL_updateShortSentMessage");
            expect(new TLGen_Updates_updates(), "TL_updates");
            expect(new TLGen_Updates_updatesCombined(), "TL_updatesCombined");
            expect(new TLGen_Updates_updatesTooLong(), "TL_updatesTooLong");
            expect(new TLMethod_updates_getDifference(), "TL_updates_getDifference");
            expect(new TLGen_updates_State(), "TLGen_updates_State");
            expect(new TL_messages_sendMessage(), "TL_messages_sendMessage");
        }
    }
    """, "PluginHookNames")
