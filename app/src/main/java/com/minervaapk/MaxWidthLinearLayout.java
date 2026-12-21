package com.minervaapk;

import android.content.Context;
import android.widget.LinearLayout;

/** Caps width (tablets, landscape) and lets the parent centre it. */
final class MaxWidthLinearLayout extends LinearLayout {
    private final int maxWidth;

    MaxWidthLinearLayout(Context context, int maxWidth) {
        super(context);
        this.maxWidth = maxWidth;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (MeasureSpec.getSize(widthMeasureSpec) > maxWidth) {
            widthMeasureSpec = MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.EXACTLY);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
