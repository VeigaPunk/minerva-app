package com.minervaapk;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The small vocabulary Minerva's code-built views share. */
final class Ui {
    final Context context;

    Ui(Context context) { this.context = context; }

    int px(int dimen) {
        return context.getResources().getDimensionPixelSize(dimen);
    }

    TextView text(int appearance) {
        TextView view = new TextView(context);
        view.setTextAppearance(appearance);
        return view;
    }

    TextView centered(int appearance) {
        TextView view = text(appearance);
        view.setGravity(Gravity.CENTER_HORIZONTAL);
        return view;
    }

    Button tonalButton() {
        Button button = new Button(context, null, 0, 0);
        button.setTextAppearance(R.style.TextAppearance_Minerva_Button);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER);
        button.setBackgroundResource(R.drawable.btn_tonal);
        int horizontal = px(R.dimen.minerva_download_padding);
        button.setPaddingRelative(horizontal, 0, horizontal, 0);
        button.setMinWidth(px(R.dimen.minerva_download_height));
        button.setFocusable(true);
        return button;
    }

    static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    static LinearLayout.LayoutParams marginTop(LinearLayout.LayoutParams params, int margin) {
        params.topMargin = margin;
        return params;
    }

    /** Sets the text and hides the view when there is none. */
    static void bindOptional(TextView view, String text) {
        view.setText(text);
        view.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
    }
}
