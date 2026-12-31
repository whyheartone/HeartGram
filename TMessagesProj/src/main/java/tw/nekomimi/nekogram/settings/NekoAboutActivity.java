package tw.nekomimi.nekogram.settings;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.R;
import org.telegram.ui.Cells.TextSettingsCell;

import app.heartgram.settings.ProjectLink;
import tw.nekomimi.nekogram.DatacenterActivity;

public class NekoAboutActivity extends BaseNekoSettingsActivity {
    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }


    private int channelRow;
    private int sourceCodeRow;
    private int datacenterStatusRow;

    @Override
    protected void updateRows() {
        super.updateRows();

        channelRow = addRow();
        sourceCodeRow = addRow();
        datacenterStatusRow = addRow();
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.About);
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == channelRow) {
            ProjectLink.CHANNEL.open(this);
        } else if (position == sourceCodeRow) {
            ProjectLink.GITHUB.open(this);
        } else if (position == datacenterStatusRow) {
            presentFragment(new DatacenterActivity(0));
        }
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            if (holder.getItemViewType() == TYPE_SETTINGS) {
                TextSettingsCell textCell = (TextSettingsCell) holder.itemView;
                if (position == channelRow) {
                    ProjectLink.CHANNEL.bind(textCell, true);
                } else if (position == sourceCodeRow) {
                    ProjectLink.GITHUB.bind(textCell, true);
                } else if (position == datacenterStatusRow) {
                    textCell.setIcon(0);
                    textCell.setText(getString(R.string.DatacenterStatus), false);
                }
            }
        }

        @Override
        public int getItemViewType(int position) {
            return TYPE_SETTINGS;
        }
    }
}
