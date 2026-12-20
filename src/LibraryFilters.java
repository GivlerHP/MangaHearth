package com.local.mangareader;

import android.view.Gravity;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.EnumMap;
import java.util.function.BiConsumer;

final class LibraryFilters extends HorizontalScrollView {
    private final ReaderStyle style;
    private final EnumMap<LibraryCategory, LinearLayout> tabs = new EnumMap<>(LibraryCategory.class);
    private final EnumMap<LibraryCategory, TextView> counts = new EnumMap<>(LibraryCategory.class);

    LibraryFilters(ReaderActivity host, LibraryCategory initial, BiConsumer<LibraryFilters, LibraryCategory> onSelect) {
        super(host);
        style = host.style;
        setHorizontalScrollBarEnabled(false);
        LinearLayout row = style.row();
        addView(row);
        for (LibraryCategory category : LibraryCategory.values()) {
            LinearLayout tab = style.column();
            tab.setMinimumWidth(style.dp(90));
            tab.setPadding(style.dp(12), style.dp(9), style.dp(12), style.dp(9));
            TextView count = style.label("0", 16, category.color, true);
            count.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            style.leadingIcon(count, category.icon, category.color, 20);
            tab.addView(count, new LinearLayout.LayoutParams(-1, -2));
            style.add(tab, style.label(category.label, 13, ReaderStyle.INK, true), 5);
            tab.setFocusable(true);
            tab.setOnClickListener(view -> {
                select(category);
                smoothScrollTo(tab.getLeft() - (getWidth() - tab.getWidth()) / 2, 0);
                onSelect.accept(this, category);
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            if (row.getChildCount() > 0) params.leftMargin = style.dp(8);
            row.addView(tab, params);
            tabs.put(category, tab);
            counts.put(category, count);
        }
        select(initial);
        post(() -> {
            LinearLayout tab = tabs.get(initial);
            scrollTo(tab.getLeft() - (getWidth() - tab.getWidth()) / 2, 0);
        });
    }

    private void select(LibraryCategory current) {
        tabs.forEach((category, tab) -> {
            tab.setSelected(category == current);
            style.accentSurface(tab, category.color, category == current);
        });
    }

    void setCount(LibraryCategory category, int count) {
        counts.get(category).setText(String.valueOf(count));
        tabs.get(category).setContentDescription(category.label + ", " + count);
    }
}
