"""Verify the actual emoji routing across personal accounts and a bot identity."""
from test_hg4_websupport import JAVA, run_java


def test_inline_emoji_actor_not_recipient(tmp_path):
    components = JAVA / "org/telegram/ui/Components"
    keyboard = (components / "EmojiView.java").read_text("utf-8")
    composer = (components / "ChatActivityEnterView.java").read_text("utf-8")
    caption = (components / "EditTextEmoji.java").read_text("utf-8")
    linked = (JAVA / "app/exteraless/chats/LinkedCustomEmoji.java").read_text("utf-8")
    assert "emojiView.configureMessageEmojis(currentAccount)" in composer
    assert "emojiView.configureMessageEmojis(emojiView.currentAccount)" in caption
    check = composer.split("public static boolean checkPremiumAnimatedEmoji(", 1)[1].split("final boolean isPremium", 1)[0]
    assert "if (UserConfig.getInstance(currentAccount).isBotAccount()) return false;" in check

    def method(source, name):
        start = source.index(name)
        return source[start:source.index("\n    }", start)+6]

    delivery = method(keyboard, "void configureMessageEmojis(").replace("app.exteraless.chats.", "")
    local = method(linked, "public static boolean canSend(")
    replace = method(linked, "private static boolean shouldReplace(")
    sticker = composer.split("public boolean allowNonPremiumCustomEmoji() {", 1)[1].split("}", 1)[0]
    run_java(tmp_path, [], {}, """
    class EmojiRouting {
        record UserConfig(boolean isBotAccount, boolean isPremium, long getClientUserId) {
            static UserConfig getInstance(int id) { return new UserConfig(id==1,id==2,100+id); }
        }
        static class NekoConfig {
            static NekoConfig localPremium=new NekoConfig();
            boolean on;
            boolean Bool() {return on;}
        }
        static class NaConfig {
            static NaConfig INSTANCE = new NaConfig();
            NaConfig getSendLockedCustomEmojiAsSticker() {return this;}
            boolean Bool() {return true;}
        }
        static class LinkedCustomEmoji {
            """ + local + replace + """
        }
        boolean localPremiumEmojis, allow;
        void allowEmojisForNonPremium(boolean value) {allow=value;}
        int currentAccount;
        long dialog_id;
        """ + delivery + """
        boolean sticker() {""" + sticker + """}
        void test() {
            for(boolean links:new boolean[]{false,true}) {
                NekoConfig.localPremium.on=links;
                for(int account:new int[]{0,1,2,1,0}) {
                    currentAccount=account;
                    configureMessageEmojis(account);
                    boolean local=links && account==0;
                    if(localPremiumEmojis!=local || allow!=(local || account==1)) throw new AssertionError();
                    for(long peer:new long[]{456,-1234,100,101,102}) {
                        dialog_id=peer;
                        if(sticker()!=(account==0 && peer!=100)) throw new AssertionError();
                        if(LinkedCustomEmoji.shouldReplace(account,peer)!=(local && peer!=100)) throw new AssertionError();
                    }
                }
            }
        }
        public static void main(String[] args) { new EmojiRouting().test(); }
    }
    """, "EmojiRouting")
