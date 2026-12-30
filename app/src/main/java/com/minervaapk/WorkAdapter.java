package com.minervaapk;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.minervaapk.data.Work;
import com.minervaapk.download.DownloadState;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;

/** Result cards: title, creator, metadata and a button that downloads, then opens. */
final class WorkAdapter extends BaseAdapter {
    /** From this font scale the metadata gets its own line instead of being cut off beside the button. */
    private static final float LARGE_TEXT_SCALE = 1.3f;

    private final Ui ui;
    private final List<Work> works;
    private final Function<Work, DownloadState> stateOf;
    private final Consumer<Work> onAction;
    private final boolean largeText;

    /** Shows {@code works} live; the owner calls {@link #notifyDataSetChanged} after changing it. */
    WorkAdapter(Ui ui, List<Work> works, Function<Work, DownloadState> stateOf, Consumer<Work> onAction) {
        this.ui = ui;
        this.works = works;
        this.stateOf = stateOf;
        this.onAction = onAction;
        largeText = ui.context.getResources().getConfiguration().fontScale >= LARGE_TEXT_SCALE;
    }

    @Override
    public int getCount() {
        return works.size();
    }

    @Override
    public Work getItem(int position) {
        return works.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public boolean areAllItemsEnabled() {
        return false;
    }

    @Override
    public boolean isEnabled(int position) {
        return false; // ListView item clicks stay off; the card and its button handle their own taps
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View row = convertView != null ? convertView : buildCard();
        RowHolder holder = (RowHolder) row.getTag();
        Work work = works.get(position);
        holder.work = work;

        String title = plain(work.getTitle());
        if (title.isEmpty()) {
            title = ui.context.getString(R.string.untitled);
        }
        holder.title.setText(title);
        Ui.bindOptional(holder.creator, plain(work.getCreator()));

        String detail = plain(work.getDetail());
        String extension = plain(work.getExtension()).toUpperCase(Locale.ROOT);
        String separator = detail.isEmpty() || extension.isEmpty() ? "" : ui.context.getString(R.string.meta_separator);
        Ui.bindOptional(holder.meta, extension + separator + detail);

        bindAction(holder, stateOf.apply(work), title);
        return row;
    }

    private void bindAction(RowHolder holder, DownloadState state, String title) {
        Button action = holder.action;
        int label;
        int description;
        int icon = 0;
        switch (state) {
            case PREPARING:
                label = R.string.cancel;
                description = R.string.download_preparing_description;
                icon = R.drawable.ic_clear;
                break;
            case RUNNING:
                label = R.string.download_running;
                description = R.string.download_running_description;
                break;
            case DONE:
                label = R.string.open;
                description = R.string.open_description;
                icon = R.drawable.ic_open;
                break;
            case FAILED:
                label = R.string.retry;
                description = R.string.download_retry_description;
                icon = R.drawable.ic_download;
                break;
            default:
                label = R.string.download;
                description = R.string.download_description;
                icon = R.drawable.ic_download;
                break;
        }
        boolean running = state == DownloadState.RUNNING;
        holder.progress.setVisibility(state == DownloadState.PREPARING ? View.VISIBLE : View.GONE);
        action.setText(label);
        action.setContentDescription(ui.context.getString(description, title));
        action.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        action.setEnabled(!running);
        action.setTextColor(ui.context.getColor(running ? R.color.minerva_ink_muted : R.color.minerva_ink));
    }

    private View buildCard() {
        FrameLayout slot = new FrameLayout(ui.context);
        slot.setPadding(0, 0, 0, ui.px(R.dimen.minerva_card_gap));

        LinearLayout card = new LinearLayout(ui.context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        int padding = ui.px(R.dimen.minerva_card_padding);
        card.setPadding(padding, padding, padding, ui.px(R.dimen.minerva_card_padding_bottom));
        slot.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // TalkBack reads the card's text as one stop; the button stays a stop of its own.
        card.setScreenReaderFocusable(true);

        RowHolder holder = new RowHolder();
        holder.title = ui.text(R.style.TextAppearance_Minerva_CardTitle);
        holder.title.setMaxLines(3);
        holder.title.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(holder.title, Ui.wrap());

        holder.creator = ui.text(R.style.TextAppearance_Minerva_CardBody);
        holder.creator.setMaxLines(2);
        holder.creator.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(holder.creator, Ui.marginTop(Ui.wrap(), ui.px(R.dimen.minerva_card_line_gap)));

        LinearLayout footer = new LinearLayout(ui.context);
        footer.setOrientation(largeText ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        footer.setGravity(largeText ? Gravity.END : Gravity.END | Gravity.CENTER_VERTICAL);
        holder.meta = ui.text(R.style.TextAppearance_Minerva_CardMeta);
        holder.meta.setSingleLine(true);
        holder.meta.setEllipsize(TextUtils.TruncateAt.END);
        footer.addView(holder.meta, largeText
                ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        holder.progress = new ProgressBar(ui.context);
        holder.progress.setIndeterminate(true);
        holder.progress.setIndeterminateTintList(ColorStateList.valueOf(ui.context.getColor(R.color.minerva_ink_secondary)));
        holder.progress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        holder.progress.setMinWidth(0);
        holder.progress.setMinHeight(0);
        int spinnerSize = ui.px(R.dimen.minerva_spinner);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(spinnerSize, spinnerSize);
        progressParams.setMarginStart(ui.px(R.dimen.minerva_small_gap));
        holder.progress.setVisibility(View.GONE);
        footer.addView(holder.progress, progressParams);

        holder.action = ui.tonalButton();
        holder.action.setCompoundDrawablePadding(ui.px(R.dimen.minerva_download_icon_gap));
        holder.action.setCompoundDrawableTintList(ColorStateList.valueOf(ui.context.getColor(R.color.minerva_ink)));
        holder.action.setOnClickListener(v -> onAction.accept(holder.work));
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(R.dimen.minerva_download_height));
        actionParams.setMarginStart(ui.px(R.dimen.minerva_small_gap));
        footer.addView(holder.action, actionParams);
        card.addView(footer, Ui.marginTop(
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                ui.px(R.dimen.minerva_card_line_gap)));

        // Truncated titles and author lists can be read in full by tapping the card.
        card.setClickable(true);
        card.setOnClickListener(v -> showDetails(holder.work));
        slot.setTag(holder);
        return slot;
    }

    private void showDetails(Work work) {
        String title = plain(work.getTitle());
        if (title.isEmpty()) title = ui.context.getString(R.string.untitled);
        String detail = plain(work.getDetail());
        String extension = plain(work.getExtension()).toUpperCase(Locale.ROOT);
        String separator = detail.isEmpty() || extension.isEmpty() ? "" : ui.context.getString(R.string.meta_separator);
        String meta = detail + separator + extension;
        String creator = plain(work.getCreator());
        String body = creator.isEmpty() ? meta : creator + (meta.isEmpty() ? "" : "\n") + meta;
        AlertDialog.Builder builder = new AlertDialog.Builder(ui.context)
                .setTitle(title)
                .setPositiveButton(android.R.string.ok, null);
        if (!body.isEmpty()) builder.setMessage(body);
        builder.show();
    }

    private static String plain(String value) {
        return value == null ? "" : value.trim();
    }

    private static final class RowHolder {
        Work work;
        TextView title;
        TextView creator;
        TextView meta;
        ProgressBar progress;
        Button action;
    }
}
