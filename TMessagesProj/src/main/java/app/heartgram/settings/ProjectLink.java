package app.heartgram.settings;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.TextSettingsCell;

/** Project links shared by HeartGram settings and the legacy About deep link. */
public enum ProjectLink {
    CHANNEL, GITHUB;

    private static final String USERNAME = "heartgramclient";
    private static final String REPOSITORY = "whyheartone/HeartGram";

    public void bind(TextSettingsCell cell, boolean divider) {
        boolean channel = this == CHANNEL;
        cell.setTextAndValue(channel ? LocaleController.getString(R.string.ProfileChannel) : "GitHub",
                channel ? "@" + USERNAME : "HeartGram", false, divider, true);
        cell.setIcon(channel ? R.drawable.msg_channel : R.drawable.github_logo_white);
    }

    public void open(BaseFragment fragment) {
        if (this == CHANNEL) {
            fragment.getMessagesController().openByUserName(USERNAME, fragment, 1);
        } else {
            Browser.openUrl(fragment.getParentActivity(), "https://github.com/" + REPOSITORY);
        }
    }
}
