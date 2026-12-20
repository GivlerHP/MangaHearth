package com.local.mangareader;

import android.app.AlertDialog;
import android.graphics.*;
import android.view.View;
import android.widget.*;
import java.util.*;

final class BookmarkMenu {
    private final ReaderActivity host;
    private View icon;

    BookmarkMenu(ReaderActivity host) {
        this.host = host;
    }

    void addButton(LinearLayout bar) {
        icon = new View(host) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path path = new Path();

            @Override protected void onDraw(Canvas canvas) {
                float unit = getWidth() / 48f;
                path.rewind();
                path.moveTo(16 * unit, 13 * unit);
                path.lineTo(32 * unit, 13 * unit);
                path.lineTo(32 * unit, 35 * unit);
                path.lineTo(24 * unit, 30 * unit);
                path.lineTo(16 * unit, 35 * unit);
                path.close();
                paint.setColor(isSelected() ? ReaderStyle.ACCENT : ReaderStyle.INK);
                paint.setStyle(isSelected() ? Paint.Style.FILL : Paint.Style.STROKE);
                paint.setStrokeWidth(2 * unit);
                canvas.drawPath(path, paint);
            }
        };
        icon.setFocusable(true);
        icon.setOnClickListener(view -> editCurrent());
        icon.setOnLongClickListener(view -> {
            show(host.current.series);
            return true;
        });
        int size = host.style.dp(48);
        bar.addView(icon, new LinearLayout.LayoutParams(size, size));
    }

    void refresh() {
        if (host.current == null || icon == null) return;
        boolean marked = host.prefs.contains(Bookmark.key(host.current.file, host.page));
        icon.setSelected(marked);
        icon.setContentDescription(marked ? "Изменить закладку" : "Добавить закладку");
    }

    private void editCurrent() {
        if (host.entering || host.seeking) return;
        Chapter chapter = host.current;
        int index = host.page;
        String key = Bookmark.key(chapter.file, index);
        Bookmark existing = Bookmark.parse(key, host.prefs.getString(key, null));
        Page page = host.pages.get(index);
        float height = (float) host.root.getWidth() * page.height / page.width;
        float fraction = host.continuous && height > 0 ? Math.min(1, host.savedOffset / height) : 0;
        edit(chapter, existing == null ? new Bookmark(index, fraction, "") : existing, existing != null);
    }

    private String title(Chapter chapter, int page) {
        return ArchivePages.chapterTitle(chapter.title) + " · Стр. " + (page + 1);
    }

    private void edit(Chapter chapter, Bookmark mark, boolean existing) {
        String key = Bookmark.key(chapter.file, mark.page);
        EditText input = new EditText(host);
        input.setHint("Комментарий к закладке");
        input.setMinLines(2);
        input.setMaxLines(6);
        input.setText(mark.comment);
        input.setSelection(input.length());
        LinearLayout body = host.style.column();
        int inset = host.style.dp(20);
        body.setPadding(inset, 0, inset, 0);
        body.addView(input);
        AlertDialog.Builder dialog = new AlertDialog.Builder(host)
            .setTitle(title(chapter, mark.page)).setView(body)
            .setPositiveButton("Сохранить", (d, which) -> {
                Bookmark updated = new Bookmark(mark.page, mark.fraction, input.getText().toString().trim());
                host.prefs.edit().putString(key, updated.encode()).apply();
                refresh();
                host.toast("Закладка сохранена");
            }).setNegativeButton("Отмена", null);
        if (existing) dialog.setNeutralButton("Удалить", (d, which) ->
            new AlertDialog.Builder(host).setTitle("Удалить закладку и комментарий?")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (confirm, button) -> {
                    host.prefs.edit().remove(key).apply();
                    refresh();
                }).show());
        dialog.show();
    }

    void show(String series) {
        Map<String, List<Bookmark>> marks = new HashMap<>();
        for (Map.Entry<String, ?> entry : host.prefs.getAll().entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith("bookmark:")) continue;
            Bookmark mark = Bookmark.parse(key, entry.getValue());
            if (mark == null) continue;
            String file = key.substring("bookmark:".length(), key.lastIndexOf(':'));
            marks.computeIfAbsent(file, ignored -> new ArrayList<>()).add(mark);
        }
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        for (Chapter chapter : host.library) {
            if (series != null && !chapter.series.equals(series)) continue;
            List<Bookmark> items = marks.get(chapter.file);
            if (items == null) continue;
            items.sort(Comparator.comparingInt(item -> item.page));
            for (Bookmark mark : items) {
                String header = (series == null ? chapter.series + "\n" : "") + title(chapter, mark.page);
                labels.add(header + (mark.comment.isEmpty() ? "" : "\n" + mark.comment));
                actions.add(() -> host.open(chapter, mark));
            }
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(host).setTitle("Закладки");
        if (labels.isEmpty()) dialog.setMessage("Нажмите значок закладки на верхней панели во время чтения.");
        else {
            ArrayAdapter<String> adapter = new ArrayAdapter<String>(host, android.R.layout.simple_list_item_1, labels) {
                @Override public View getView(int position, View row, android.view.ViewGroup parent) {
                    TextView view = (TextView) super.getView(position, row, parent);
                    view.setSingleLine(false);
                    view.setMaxLines(5);
                    view.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    int pad = host.style.dp(16);
                    view.setPadding(pad, pad, pad, pad);
                    view.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
                    return view;
                }
            };
            dialog.setAdapter(adapter, (d, index) -> actions.get(index).run());
        }
        dialog.setNegativeButton("Закрыть", null).show();
    }
}
