package com.local.mangareader;

import java.util.List;

final class Page {
    final String name;
    final int width, height, top, sourceHeight, sourceIndex;

    private Page(String name, int width, int height, int top, int sourceHeight, int sourceIndex) {
        this.name = name;
        this.width = width;
        this.height = height;
        this.top = top;
        this.sourceHeight = sourceHeight;
        this.sourceIndex = sourceIndex;
    }

    static void append(List<Page> result, String name, int width, int height, int sourceIndex) {
        // Equal slices keep the final panel from becoming a tiny page in paged mode.
        int parts = 1;
        if (height > 3L * width && ((long) width * height > 3_000_000L || height > 4096)) {
            int maxHeight = Math.max(512, Math.min(3072, Math.min(width * 2, 3_000_000 / width)));
            parts = (int) ((height + (long) maxHeight - 1) / maxHeight);
        }
        int top = 0;
        for (int i = 1; i <= parts; i++) {
            int bottom = (int) ((long) height * i / parts);
            result.add(new Page(name, width, bottom - top, top, height, sourceIndex));
            top = bottom;
        }
    }

    static int fromOriginal(List<Page> pages, int original, int offset, int screenWidth) {
        int index = 0;
        for (int i = 0; i < pages.size(); i++) {
            Page part = pages.get(i);
            if (part.sourceIndex > original) break;
            if (part.sourceIndex == original && part.screenTop(screenWidth) > offset) break;
            index = i;
        }
        return index;
    }

    int screenTop(int screenWidth) {
        return Math.round((float) top * screenWidth / width);
    }
}
