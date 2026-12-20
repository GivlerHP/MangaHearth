package com.local.mangareader;

import java.util.regex.Pattern;

final class Bookmark {
    private static final Pattern KEY = Pattern.compile("bookmark:[a-f0-9]{64}\\.cbz:(0|[1-9][0-9]{0,8})");
    final int page;
    final float fraction;
    final String comment;

    Bookmark(int page, float fraction, String comment) {
        this.page = page;
        this.fraction = fraction;
        this.comment = comment;
    }

    static String key(String file, int page) {
        return "bookmark:" + file + ":" + page;
    }

    static boolean validKey(String key) {
        return KEY.matcher(key).matches();
    }

    String encode() {
        return fraction + "\n" + comment;
    }

    static Bookmark parse(String key, Object value) {
        if (!validKey(key) || !(value instanceof String)) return null;
        String text = (String) value;
        int separator = text.indexOf('\n');
        if (separator < 1) return null;
        try {
            float fraction = Float.parseFloat(text.substring(0, separator));
            if (!Float.isFinite(fraction) || fraction < 0 || fraction > 1) return null;
            int page = Integer.parseInt(key.substring(key.lastIndexOf(':') + 1));
            return new Bookmark(page, fraction, text.substring(separator + 1));
        } catch (NumberFormatException error) {
            return null;
        }
    }
}
