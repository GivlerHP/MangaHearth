package com.local.mangareader;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

final class ReaderStyle {
    static final int BG = 0xff151419, CARD = 0xff24222b, INK = 0xfffaf7fb,
        MUTED = 0xffbdb7c7, ACCENT = 0xffdcb3ff, DARK = 0xff302138;
    private final Context context;

    ReaderStyle(Context context) {
        this.context = context;
    }

    int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    GradientDrawable surface(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    TextView label(String title, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(title);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    Drawable icon(String name, int color, int size) {
        int id = context.getResources().getIdentifier("ic_" + name, "drawable", context.getPackageName());
        Drawable drawable = context.getDrawable(id).mutate();
        drawable.setTint(color);
        drawable.setBounds(0, 0, dp(size), dp(size));
        return drawable;
    }

    void leadingIcon(TextView view, String name, int color, int size) {
        view.setCompoundDrawablesRelative(icon(name, color, size), null, null, null);
        view.setCompoundDrawablePadding(dp(7));
    }

    void accentSurface(View view, int color, boolean selected) {
        GradientDrawable surface = surface(selected ? (color & 0xffffff) | 0x26000000 : CARD, 14);
        if (selected) surface.setStroke(dp(1), (color & 0xffffff) | 0xa0000000);
        view.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x24ffffff), surface, null));
    }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    LinearLayout row() {
        LinearLayout layout = new LinearLayout(context);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    TextView button(String title, boolean primary, Runnable action) {
        TextView view = label(title, 14, primary ? DARK : INK, true);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(48));
        view.setPadding(dp(14), dp(4), dp(14), dp(4));
        view.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x24ffffff),
            surface(primary ? ACCENT : CARD, 12), null));
        view.setFocusable(true);
        view.setOnClickListener(v -> action.run());
        return view;
    }

    void add(LinearLayout layout, View view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        layout.addView(view, params);
    }
}
