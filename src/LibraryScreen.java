package com.local.mangareader;

import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.zip.ZipFile;
import static com.local.mangareader.ReaderActivity.BACKUP_EXPORT;
import static com.local.mangareader.ReaderActivity.BACKUP_IMPORT;
import static com.local.mangareader.ReaderStyle.*;
import static com.local.mangareader.ArchivePages.*;

final class LibraryScreen {
    private final ReaderActivity host;
    private final ReaderStyle style;
    private String filter = "Все";
    private static final String[] STATUSES = {"Читаю", "Прочитано", "В планах", "Отложено", "Брошено"};
    private String query = "";
    private final Map<String, Integer> positions = new HashMap<>();
    private final android.util.LruCache<String, Bitmap> covers = new android.util.LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap bitmap) {
            return bitmap.getAllocationByteCount();
        }
    };
    private volatile int coverVersion;

    void suspend() {
        coverVersion++;
    }

    LibraryScreen(ReaderActivity host, ReaderStyle style) {
        this.host = host;
        this.style = style;
    }

    String plural(int count, String one, String few, String many) {
        int digit = count % 10, last = count % 100;
        return count + " " + (last >= 11 && last <= 14 ? many : digit == 1 ? one : digit >= 2 && digit <= 4 ? few : many);
    }

    void show() {
        host.leaveReader();
        suspend();
        String section = host.selectedSeries;
        ScrollView list = new ScrollView(host);
        list.setFillViewport(true);
        list.setClipToPadding(false);
        host.root.addView(list, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout body = style.column();
        body.setPadding(style.dp(22), style.dp(28), style.dp(22), style.dp(28));
        list.addView(body);
        int previousPosition = positions.getOrDefault(section, 0);
        list.setOnScrollChangeListener((view, x, y, previousX, previousY) -> positions.put(section, y));
        list.post(() -> list.scrollTo(0, previousPosition));

        if (host.selectedSeries != null) {
            TextView back = style.button("‹  Библиотека", false, () -> {
                host.selectedSeries = null;
                show();
            });
            body.addView(back, new LinearLayout.LayoutParams(-2, -2));
            Chapter first = null;
            int chapterCount = 0;
            for (Chapter item : host.library) if (item.series.equals(host.selectedSeries)) {
                if (first == null) first = item;
                chapterCount++;
            }
            if (first != null) {
                Chapter initial = first;
                Chapter target = host.resume != null && host.resume.series.equals(host.selectedSeries) ? host.resume : initial;
                style.add(body, seriesFeature(initial, host.selectedSeries,
                    plural(chapterCount, "глава", "главы", "глав"), () -> host.open(target)), 16);
                String series = host.selectedSeries;
                LinearLayout tools = style.row();
                tools.addView(style.button(status(series) + "  ▾", false, () -> statusMenu(series)),
                    new LinearLayout.LayoutParams(0, -2, 1));
                TextView star = style.button(favorite(series) ? "★" : "☆", favorite(series), () -> toggleFavorite(series));
                star.setTextSize(22);
                star.setContentDescription(favorite(series) ? "Убрать из любимого" : "Добавить в любимое");
                tools.addView(star);
                TextView more = style.button("⋯", false, () -> seriesMenu(series));
                more.setContentDescription("Действия с серией");
                tools.addView(more);
                style.add(body, tools, 12);
                style.add(body, style.button("Закладки серии", false, () -> host.bookmarks.show(series)), 8);
                style.add(body, style.label("Главы", 24, INK, true), 20);
            }
            long size = 0;
            for (Chapter item : host.library) if (item.series.equals(host.selectedSeries))
                size += new File(host.getFilesDir(), item.file).length();
            style.add(body, style.label(android.text.format.Formatter.formatFileSize(host, size), 14, MUTED, false), 5);
            for (Chapter chapter : host.library) if (chapter.series.equals(host.selectedSeries)) {
                int count = host.prefs.getInt("count:" + chapter.file, 0);
                String detail = count == 0 ? "Открыть главу" : "Страница " +
                    (host.prefs.getInt("page:" + chapter.file, 0) + 1) + " из " + count;
                if (host.prefs.getBoolean("read:" + chapter.file, false)) detail = "Прочитано";
                View card = chapterRow(chapter, detail);
                card.setOnLongClickListener(v -> { chapterMenu(chapter); return true; });
                style.add(body, card, 10);
            }
            return;
        }

        LinearLayout heading = style.row();
        TextView wordmark = style.label("MangaHearth", 30, INK, true);
        wordmark.setLetterSpacing(-.04f);
        heading.addView(wordmark, new LinearLayout.LayoutParams(0, -2, 1));
        TextView settings = style.button("⋯", false, this::libraryMenu);
        settings.setContentDescription("Настройки библиотеки");
        heading.addView(settings);
        body.addView(heading);
        LinearLayout actions = style.row();
        actions.addView(style.button("＋  Импорт ZIP / CBZ", true, () -> host.choose(false)), new LinearLayout.LayoutParams(1, -2, 1));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(1, -2, 1);
        second.leftMargin = style.dp(10);
        actions.addView(style.button("Папка", false, () -> host.choose(true)), second);
        style.add(body, actions, 19);
        host.importStatus = null;
        if (host.importing) {
            host.importStatus = style.label(host.repairing ? "Проверяю ранее импортированные архивы…" : "Импорт файлов…", 15, ACCENT, true);
            style.add(body, host.importStatus, 14);
        }
        if (host.resume != null) {
            Chapter last = host.resume;
            style.add(body, style.label("Продолжить чтение", 19, INK, true), 24);
            style.add(body, seriesFeature(last, last.series, chapterTitle(last.title) + "  ·  Стр. " +
                (host.prefs.getInt("page:" + last.file, 0) + 1), () -> host.open(last)), 9);
        }
        EditText search = new EditText(host);
        search.setSingleLine(true);
        search.setHint("Поиск по названию");
        search.setTextColor(INK);
        search.setHintTextColor(MUTED);
        search.setPadding(style.dp(14), style.dp(5), style.dp(14), style.dp(5));
        search.setMinHeight(style.dp(48));
        search.setBackground(style.surface(CARD, 15));
        search.setText(query);
        body.setFocusableInTouchMode(true);
        body.requestFocus();
        style.add(body, search, 22);
        LinearLayout collection = style.column();
        HorizontalScrollView tabs = new HorizontalScrollView(host);
        tabs.setHorizontalScrollBarEnabled(false);
        LinearLayout filters = style.row();
        tabs.addView(filters);
        for (String label : new String[]{"Все", "Любимое", "Читаю", "Прочитано", "В планах", "Отложено", "Брошено"}) {
            TextView tab = style.button(label, false, () -> {
                filter = label;
                for (int i = 0; i < filters.getChildCount(); i++) {
                    TextView item = (TextView) filters.getChildAt(i);
                    selectTab(item, label.contentEquals(item.getText()));
                }
                fillCollection(collection);
            });
            selectTab(tab, filter.equals(label));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.rightMargin = style.dp(6);
            filters.addView(tab, params);
            if (filter.equals(label)) tabs.post(() -> tabs.scrollTo(tab.getLeft(), 0));
        }
        style.add(body, tabs, 12);
        style.add(body, collection, 8);
        fillCollection(collection);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                query = value.toString();
                fillCollection(collection);
            }
            @Override public void afterTextChanged(Editable value) {}
        });
    }

    void fillCollection(LinearLayout body) {
        body.removeAllViews();
        LinkedHashMap<String, ArrayList<Chapter>> groups = new LinkedHashMap<>();
        ArrayList<Chapter> ordered = new ArrayList<>(host.library);
        if (host.prefs.getBoolean("sortRecent", true)) {
            Map<String, Long> recent = new HashMap<>();
            for (Chapter chapter : ordered) {
                long time = host.prefs.getLong("time:" + chapter.file, 0);
                recent.put(chapter.series, Math.max(recent.getOrDefault(chapter.series, 0L), time));
            }
            ordered.sort((a, b) -> Long.compare(recent.get(b.series), recent.get(a.series)));
        }
        for (Chapter chapter : ordered) {
            if (!chapter.series.toLowerCase(Locale.ROOT).contains(query.trim().toLowerCase(Locale.ROOT))) continue;
            ArrayList<Chapter> chapters = groups.get(chapter.series);
            if (chapters == null) {
                chapters = new ArrayList<>();
                groups.put(chapter.series, chapters);
            }
            chapters.add(chapter);
        }
        for (String key : host.prefs.getAll().keySet()) {
            if (!key.startsWith("history:") || !host.prefs.getBoolean(key, false)) continue;
            String name = key.substring("history:".length());
            if (name.toLowerCase(Locale.ROOT).contains(query.trim().toLowerCase(Locale.ROOT)))
                groups.putIfAbsent(name, new ArrayList<>());
        }
        groups.entrySet().removeIf(entry -> {
            String name = entry.getKey();
            if (filter.equals("Все")) return entry.getValue().isEmpty();
            if (filter.equals("Любимое")) return !favorite(name);
            return !filter.equals(status(name, entry.getValue()));
        });
        if (groups.isEmpty()) {
            LinearLayout empty = style.column();
            empty.setPadding(style.dp(20), style.dp(24), style.dp(20), style.dp(24));
            empty.setBackground(style.surface(CARD, 22));
            empty.addView(style.label(host.library.isEmpty() && filter.equals("Все") ? "Здесь появится ваша манга" : "Ничего не найдено", 22, INK, true));
            if (host.library.isEmpty() && filter.equals("Все")) style.add(empty, style.label("Выберите архивы CBZ или ZIP с изображениями. Чтобы собрать главы в одну серию, импортируйте её папку.", 16, MUTED, false), 10);
            style.add(body, empty, 24);
        } else {
            style.add(body, style.label("Коллекция", 22, INK, true), 20);
            int width = host.getResources().getConfiguration().screenWidthDp;
            int columns = Math.max(2, Math.min(5, (width - 32) / 145));
            LinearLayout shelf = null;
            int slot = 0;
            for (Map.Entry<String, ArrayList<Chapter>> entry : groups.entrySet()) {
                if (slot == 0) {
                    shelf = style.row();
                    shelf.setGravity(Gravity.TOP);
                    style.add(body, shelf, 12);
                }
                String name = entry.getKey();
                ArrayList<Chapter> chapters = entry.getValue();
                if (chapters.isEmpty()) {
                    TextView item = style.button(name + "\nПрочитано · без файлов", false, () -> historyMenu(name));
                    item.setMinHeight(style.dp(130));
                    addTile(shelf, item, slot++);
                    if (slot == columns) slot = 0;
                    continue;
                }
                int read = 0;
                for (Chapter chapter : chapters) if (host.prefs.getBoolean("read:" + chapter.file, false)) read++;
                String detail = plural(chapters.size(), "глава", "главы", "глав");
                detail = (favorite(name) ? "★  " : "") + status(name, chapters) + "\n" + detail;
                if (read > 0) detail += "  ·  " + read + "/" + chapters.size();
                View card = coverCard(chapters.get(0), name, detail, () -> {
                    host.selectedSeries = name;
                    show();
                });
                card.setOnLongClickListener(view -> {
                    seriesMenu(name);
                    return true;
                });
                addTile(shelf, card, slot++);
                if (slot == columns) slot = 0;
            }
            if (slot > 0) {
                for (; slot < columns; slot++) addTile(shelf, new Space(host), slot);
            }
        }
    }

    private void selectTab(TextView tab, boolean active) {
        tab.setSelected(active);
        tab.setTextColor(active ? DARK : INK);
        tab.setBackground(style.surface(active ? ACCENT : CARD, 16));
    }

    private boolean favorite(String name) {
        return host.prefs.getBoolean("favorite:" + name, false);
    }

    private void toggleFavorite(String name) {
        host.prefs.edit().putBoolean("favorite:" + name, !favorite(name)).apply();
        show();
    }

    private List<Chapter> chaptersOf(String name) {
        List<Chapter> chapters = new ArrayList<>();
        for (Chapter chapter : host.library) if (chapter.series.equals(name)) chapters.add(chapter);
        return chapters;
    }

    private String status(String name) {
        return status(name, chaptersOf(name));
    }

    private String status(String name, List<Chapter> chapters) {
        if (chapters.isEmpty()) return "Прочитано";
        String manual = host.prefs.getString("status:" + name, null);
        if (manual != null) return manual;
        boolean started = false, finished = true;
        for (Chapter chapter : chapters) {
            boolean read = host.prefs.getBoolean("read:" + chapter.file, false);
            finished &= read;
            started |= read || host.prefs.contains("time:" + chapter.file);
        }
        if (finished) return "Прочитано";
        return started ? "Читаю" : "В планах";
    }

    private void statusMenu(String name) {
        String[] choices = Arrays.copyOf(STATUSES, STATUSES.length + 1);
        choices[STATUSES.length] = "Автоматически по прогрессу";
        String manual = host.prefs.getString("status:" + name, null);
        int selected = manual == null ? STATUSES.length : Arrays.asList(STATUSES).indexOf(manual);
        new android.app.AlertDialog.Builder(host).setTitle(name)
            .setSingleChoiceItems(choices, selected, (dialog, index) -> {
                dialog.dismiss();
                android.content.SharedPreferences.Editor edit = host.prefs.edit();
                if (index == STATUSES.length) edit.remove("status:" + name);
                else edit.putString("status:" + name, STATUSES[index]);
                edit.remove("history:" + name).apply();
                show();
            }).show();
    }

    private void seriesMenu(String name) {
        String[] actions = {"Статус чтения", favorite(name) ? "Убрать из любимого" : "Добавить в любимое",
            "Удалить и оставить в прочитанном", "Удалить из библиотеки"};
        new android.app.AlertDialog.Builder(host).setTitle(name).setItems(actions, (dialog, index) -> {
            if (index == 0) statusMenu(name);
            else if (index == 1) toggleFavorite(name);
            else confirmSeriesRemoval(name, index == 2);
        }).show();
    }

    private void historyMenu(String name) {
        new android.app.AlertDialog.Builder(host).setTitle(name)
            .setMessage("Файлы удалены. Для чтения импортируйте серию заново.")
            .setPositiveButton("Импорт", (dialog, which) -> host.choose(false))
            .setNeutralButton(favorite(name) ? "Убрать из любимого" : "В любимое",
                (dialog, which) -> toggleFavorite(name))
            .setNegativeButton("Забыть", (dialog, which) -> confirmSeriesRemoval(name, false)).show();
    }

    private void confirmSeriesRemoval(String name, boolean remember) {
        List<Chapter> chapters = chaptersOf(name);
        String message = chapters.isEmpty() ? "Удалить запись из истории и любимого?"
            : "Приложение удалит свои копии глав (" + chapters.size() + "). Исходные архивы сохранятся. "
                + (remember ? "Название останется в разделе «Прочитано»." : "Запись о серии и отметка «Любимое» будут удалены.");
        new android.app.AlertDialog.Builder(host).setTitle(name).setMessage(message)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Удалить", (dialog, which) -> removeSeries(name, remember)).show();
    }

    private void removeSeries(String name, boolean remember) {
        if (host.importing) {
            host.toast("Дождитесь завершения импорта");
            return;
        }
        List<Chapter> chapters = chaptersOf(name);
        android.content.SharedPreferences.Editor edit = host.prefs.edit();
        if (remember) {
            edit.putBoolean("history:" + name, true).putString("status:" + name, "Прочитано");
            for (Chapter chapter : chapters) edit.putBoolean("read:" + chapter.file, true);
            if (!edit.commit()) {
                host.toast("Не удалось сохранить историю");
                return;
            }
        }
        int failed = 0;
        edit = host.prefs.edit();
        for (Chapter chapter : chapters) {
            File copy = new File(host.getFilesDir(), chapter.file);
            if (copy.exists() && !copy.delete()) {
                failed++;
                continue;
            }
            host.library.remove(chapter);
            covers.remove(chapter.file);
            if (host.resume == chapter) edit.remove("resume");
            edit.remove("title:" + chapter.file).remove("series:" + chapter.file)
                .remove("archiveChecked:" + chapter.file);
        }
        if (!remember && failed == 0)
            edit.remove("history:" + name).remove("favorite:" + name).remove("status:" + name);
        edit.apply();
        host.updateResume();
        host.selectedSeries = null;
        if (failed > 0) host.toast("Не удалось удалить глав: " + failed);
        else if (remember) filter = "Прочитано";
        show();
    }

    private void addTile(LinearLayout shelf, View tile, int slot) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (slot > 0) params.leftMargin = style.dp(10);
        shelf.addView(tile, params);
    }

    private View coverCard(Chapter chapter, String title, String detail, Runnable action) {
        LinearLayout tile = style.column();
        tile.setBackground(style.surface(CARD, 14));
        tile.setClipToOutline(true);
        ImageView cover = new ImageView(host) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = MeasureSpec.getSize(widthSpec);
                setMeasuredDimension(width, Math.round(width * 1.36f));
            }
        };
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackgroundColor(DARK);
        tile.addView(cover, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout caption = style.column();
        caption.setPadding(style.dp(10), style.dp(9), style.dp(10), style.dp(11));
        TextView name = style.label(title, 15, INK, true);
        name.setLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        caption.addView(name);
        TextView status = style.label(detail, 12, MUTED, false);
        status.setMaxLines(2);
        status.setEllipsize(TextUtils.TruncateAt.END);
        style.add(caption, status, 3);
        tile.addView(caption);
        tile.setForeground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x29ffffff), null, style.surface(INK, 14)));
        tile.setOnClickListener(view -> action.run());
        tile.setFocusable(true);
        loadCover(chapter, cover);
        return tile;
    }

    View seriesFeature(Chapter chapter, String title, String detail, Runnable action) {
        FrameLayout card = new FrameLayout(host);
        card.setBackground(style.surface(DARK, 22));
        card.setClipToOutline(true);
        ImageView cover = new ImageView(host);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        int height = style.dp(230);
        card.addView(cover, new FrameLayout.LayoutParams(-1, height));
        View shade = new View(host);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] {0x05000000, 0x16000000, 0xee111217}));
        card.addView(shade, new FrameLayout.LayoutParams(-1, height));
        LinearLayout text = style.column();
        text.setPadding(style.dp(18), 0, style.dp(18), style.dp(16));
        FrameLayout.LayoutParams caption = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        card.addView(text, caption);
        TextView name = style.label(title, 28, INK, true);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(name);
        style.add(text, style.label(detail, 14, ACCENT, true), 4);
        card.setOnClickListener(v -> action.run());
        card.setFocusable(true);
        loadCover(chapter, cover);
        return card;
    }

    private void loadCover(Chapter chapter, ImageView cover) {
        Bitmap cached = covers.get(chapter.file);
        if (cached != null) {
            cover.setImageBitmap(cached);
            return;
        }
        int ticket = coverVersion;
        int width = style.dp(340);
        host.covers.submit(() -> {
            if (ticket != coverVersion) return;
            Bitmap bitmap = covers.get(chapter.file);
            if (bitmap == null) {
                try (ZipFile zip = host.archive(chapter)) {
                    List<String> files = names(zip);
                    if (files.isEmpty()) return;
                    bitmap = decode(zip, files.get(0), width);
                    if (bitmap == null) return;
                    covers.put(chapter.file, bitmap);
                } catch (IOException error) {
                    return;
                }
            }
            Bitmap result = bitmap;
            host.runOnUiThread(() -> {
                if (ticket == coverVersion) cover.setImageBitmap(result);
            });
        });
    }

    View chapterRow(Chapter chapter, String detail) {
        LinearLayout card = style.row();
        card.setPadding(style.dp(16), style.dp(12), style.dp(12), style.dp(12));
        card.setBackground(style.surface(CARD, 12));
        LinearLayout text = style.column();
        text.addView(style.label(chapterTitle(chapter.title), 17, INK, true));
        style.add(text, style.label(detail, 13, MUTED, false), 4);
        card.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        TextView menu = style.button("⋯", false, () -> chapterMenu(chapter));
        menu.setContentDescription("Действия с главой");
        card.addView(menu);
        card.setOnClickListener(v -> host.open(chapter));
        return card;
    }

    void chapterMenu(Chapter chapter) {
        boolean read = host.prefs.getBoolean("read:" + chapter.file, false);
        new android.app.AlertDialog.Builder(host).setTitle(chapter.title)
            .setItems(new String[]{read ? "Снять отметку о прочтении" : "Отметить прочитанной", "Удалить из библиотеки"},
                (dialog, option) -> {
                    if (option == 0) {
                        host.prefs.edit().putBoolean("read:" + chapter.file, !read).apply();
                        show();
                    } else confirmRemove(chapter);
                }).show();
    }

    void confirmRemove(Chapter chapter) {
        new android.app.AlertDialog.Builder(host).setTitle("Удалить главу?")
            .setMessage("Будет удалена копия в приложении. Исходный архив останется на месте.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Удалить", (dialog, which) -> {
                File file = new File(host.getFilesDir(), chapter.file);
                if (file.exists() && !file.delete()) {
                    host.toast("Не удалось удалить главу");
                    return;
                }
                host.library.remove(chapter);
                if (host.resume == chapter) {
                    host.resume = null;
                    host.prefs.edit().remove("resume").apply();
                }
                if (Objects.equals(host.selectedSeries, chapter.series)
                    && host.library.stream().noneMatch(item -> item.series.equals(chapter.series))) host.selectedSeries = null;
                show();
            }).show();
    }

    void libraryMenu() {
        new android.app.AlertDialog.Builder(host).setTitle("Настройки библиотеки")
            .setItems(new String[]{"Сортировка", "Экспорт прогресса", "Импорт прогресса", "Все закладки"}, (dialog, option) -> {
                if (option == 3) { host.bookmarks.show(null); return; }
                if (option == 0) {
                    new android.app.AlertDialog.Builder(host).setTitle("Сортировка")
                        .setSingleChoiceItems(new String[]{"Недавно открытые", "По названию"},
                            host.prefs.getBoolean("sortRecent", true) ? 0 : 1, (picker, index) -> {
                                host.prefs.edit().putBoolean("sortRecent", index == 0).apply();
                                picker.dismiss();
                                show();
                            }).show();
                    return;
                }
                if (host.importing) { host.toast("Дождитесь завершения импорта"); return; }
                Intent intent = new Intent(option == 1 ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
                intent.setType(option == 1 ? "application/json" : "*/*");
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                if (option == 1) intent.putExtra(Intent.EXTRA_TITLE, "manga-reader-progress.json");
                host.startActivityForResult(intent, option == 1 ? BACKUP_EXPORT : BACKUP_IMPORT);
            }).show();
    }
}
