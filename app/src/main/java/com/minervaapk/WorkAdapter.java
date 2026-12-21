package com.minervaapk;

import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.minervaapk.data.Work;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Result cards: title, creator, metadata and a Download button. */
final class WorkAdapter extends BaseAdapter {
    /** From this font scale the metadata gets its own line instead of being cut off beside the button. */
    private static final float LARGE_TEXT_SCALE = 1.3f;

    private final Ui ui;
    private final List<Work> works;
    private final Consumer<Work> onDownload;
    private final boolean largeText;

    /** Shows {@code works} live; the owner calls {@link #notifyDataSetChanged} after changing it. */
    WorkAdapter(Ui ui, List<Work> works, Consumer<Work> onDownload) {
        this.ui = ui;
        this.works = works;
        this.onDownload = onDownload;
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
        return false; // the card itself is not an action; its Download button is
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
        Ui.bindOptional(holder.meta, detail + separator + extension);

        holder.download.setContentDescription(ui.context.getString(R.string.download_description, title));
        return row;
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


        holder.download = ui.tonalButton();
        holder.download.setText(R.string.download);
        holder.download.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_download, 0, 0, 0);
        holder.download.setCompoundDrawablePadding(ui.px(R.dimen.minerva_download_icon_gap));
        holder.download.setCompoundDrawableTintList(ColorStateList.valueOf(ui.context.getColor(R.color.minerva_ink)));
        holder.download.setOnClickListener(v -> onDownload.accept(holder.work));
        LinearLayout.LayoutParams downloadParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ui.px(R.dimen.minerva_download_height));
        downloadParams.setMarginStart(ui.px(R.dimen.minerva_small_gap));
        footer.addView(holder.download, downloadParams);
        card.addView(footer, Ui.marginTop(
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                ui.px(R.dimen.minerva_card_line_gap)));

        slot.setTag(holder);
        return slot;
    }

    private static String plain(String value) {
        return value == null ? "" : value.trim();
    }

    private static final class RowHolder {
        Work work;
        TextView title;
        TextView creator;
        TextView meta;
        Button download;
    }
}
