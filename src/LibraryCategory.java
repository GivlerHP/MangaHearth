package com.local.mangareader;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

enum LibraryCategory {
    ALL("Все", "grid", 0xffdcb3ff),
    FAVORITE("Любимое", "heart", 0xffff91ad),
    READING("Читаю", "book", 0xff87caff),
    FINISHED("Прочитано", "done", 0xff76e1bc),
    PLANNED("В планах", "ribbon", 0xffb9afff),
    PAUSED("Отложено", "pause", 0xffffca75),
    DROPPED("Брошено", "close", 0xffff998c);

    static final List<LibraryCategory> STATUSES = Collections.unmodifiableList(
        Arrays.asList(READING, FINISHED, PLANNED, PAUSED, DROPPED));

    final String label;
    final String icon;
    final int color;

    LibraryCategory(String label, String icon, int color) {
        this.label = label;
        this.icon = icon;
        this.color = color;
    }

    static LibraryCategory savedStatus(String label) {
        for (LibraryCategory status : STATUSES) if (status.label.equals(label)) return status;
        return null;
    }

    static LibraryCategory resolve(String manual, int total, int read, boolean opened) {
        if (total == 0) return FINISHED;
        LibraryCategory override = savedStatus(manual);
        if (override != null) return override;
        if (read == total) return FINISHED;
        return read > 0 || opened ? READING : PLANNED;
    }

    boolean matches(LibraryCategory status, boolean favorite, boolean local) {
        if (this == ALL) return local;
        if (this == FAVORITE) return favorite;
        return this == status;
    }
}
