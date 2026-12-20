package com.local.mangareader;

import java.util.UUID;
import java.util.regex.Pattern;

final class Pin {
    private static final Pattern KEY = Pattern.compile("pin:[a-f0-9]{64}\\.cbz:[a-f0-9]{32}");
    static final String[] CATEGORIES = {"Важное", "Романтика", "Сюжет", "Цитата", "Перечитать"};
    static final int[] COLORS = {0xffffc857, 0xffff7895, 0xffc292ff, 0xff67bcff, 0xff63d7ab};
    final String key, file, title, note;
    final int page, category;
    final float x, y;

    private Pin(String key, String file, int page, float x, float y, int category, String title, String note) {
        this.key = key;
        this.file = file;
        this.page = page;
        this.x = x;
        this.y = y;
        this.category = category;
        this.title = title;
        this.note = note;
    }

    static Pin create(String file, int page, float x, float y) {
        String key = "pin:" + file + ":" + UUID.randomUUID().toString().replace("-", "");
        return new Pin(key, file, page, x, y, 0, "", "");
    }

    int targetPage(int pageCount) {
        return Math.min(page, pageCount - 1);
    }

    int scrollOffset(Page target, int width, int viewportHeight) {
        // The progress bar tracks the top edge. Keep it on the pinned page when centering.
        float position = y * width * target.height / target.width;
        return Math.max(0, Math.round(position - viewportHeight / 2f));
    }

    Pin edit(int category, String title, String note) {
        return new Pin(key, file, page, x, y, category, title, note);
    }

    String encode() {
        return page + "\n" + x + "\n" + y + "\n" + category + "\n" + title.replace('\n', ' ') + "\n" + note;
    }

    static boolean validKey(String key) {
        return KEY.matcher(key).matches();
    }

    static Pin parse(String key, Object value) {
        if (Bookmark.validKey(key)) {
            Bookmark old = Bookmark.parse(key, value);
            if (old == null) return null;
            String file = key.split(":")[1];
            return new Pin(key, file, old.page, .5f, old.fraction, 0, "", old.comment);
        }
        if (!validKey(key) || !(value instanceof String)) return null;
        String[] fields = ((String) value).split("\n", 6);
        if (fields.length != 6) return null;
        try {
            int page = Integer.parseInt(fields[0]);
            float x = Float.parseFloat(fields[1]), y = Float.parseFloat(fields[2]);
            int category = Integer.parseInt(fields[3]);
            if (page < 0 || page >= 100_000_000 || category < 0 || category >= COLORS.length
                    || !(x >= 0 && x <= 1 && y >= 0 && y <= 1)) return null;
            return new Pin(key, key.split(":")[1], page, x, y, category, fields[4], fields[5]);
        } catch (NumberFormatException invalid) {
            return null;
        }
    }
}
