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
import static com.local.mangareader.LibraryCategory.*;
import static com.local.mangareader.ArchivePages.*;

final class LibraryScreen {
    private final ReaderActivity host;
    private final ReaderStyle style;
    private LibraryCategory filter = ALL;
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
                Chapter target = initial;
                long latest = 0;
                for (Chapter chapter : chaptersOf(section)) {
                    long time = host.prefs.getLong("time:" + chapter.file, 0);
                    if (time > latest) {
                        target = chapter;
                        latest = time;
                    }
                }
                Chapter start = target;
                style.add(body, seriesFeature(initial, host.selectedSeries,
                    latest == 0 ? plural(chapterCount, "глава", "главы", "глав")
                        : "Продолжить · " + chapterTitle(start.title) + " · Стр. " +
                            (host.prefs.getInt("page:" + start.file, 0) + 1), () -> host.open(start)), 16);
                String series = host.selectedSeries;
                LinearLayout tools = style.row();
                LibraryCategory status = new SeriesState(series, chaptersOf(series)).status;
                TextView changeStatus = style.button(status.label + "  ▾", false, () -> statusMenu(series));
                style.leadingIcon(changeStatus, status.icon, status.color, 21);
                style.accentSurface(changeStatus, status.color, true);
                changeStatus.setTextColor(status.color);
                tools.addView(changeStatus, new LinearLayout.LayoutParams(0, -2, 1));
                LinearLayout.LayoutParams heart = new LinearLayout.LayoutParams(style.dp(48), style.dp(48));
                heart.leftMargin = heart.rightMargin = style.dp(8);
                tools.addView(favoriteButton(series, false, null), heart);
                TextView more = style.button("⋯", false, () -> seriesMenu(series));
                more.setContentDescription("Действия с серией");
                tools.addView(more);
                style.add(body, tools, 12);
                TextView pins = style.button("Метки серии", false, () -> host.pins.show(series));
                style.leadingIcon(pins, "pin", ACCENT, 19);
                style.add(body, pins, 8);
                style.add(body, style.label("Главы", 24, INK, true), 20);
            }
            long size = 0;
            for (Chapter item : host.library) if (item.series.equals(host.selectedSeries))
                size += new File(host.getFilesDir(), item.file).length();
            style.add(body, style.label(android.text.format.Formatter.formatFileSize(host, size), 14, MUTED, false), 5);
            for (Chapter chapter : host.library) if (chapter.series.equals(host.selectedSeries)) {
                View card = chapterRow(chapter);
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
            style.add(body, resumeCard(last), 9);
        }
        EditText search = new EditText(host);
        search.setSingleLine(true);
        search.setHint("Поиск по названию");
        search.setTextColor(INK);
        search.setHintTextColor(MUTED);
        search.setPadding(style.dp(14), style.dp(5), style.dp(14), style.dp(5));
        search.setMinHeight(style.dp(48));
        search.setBackground(style.surface(CARD, 15));
        style.leadingIcon(search, "search", MUTED, 21);
        search.setText(query);
        body.setFocusableInTouchMode(true);
        body.requestFocus();
        style.add(body, search, 22);
        LinearLayout collection = style.column();
        LibraryFilters tabs = new LibraryFilters(host, filter, (sender, category) -> {
            filter = category;
            fillCollection(collection, sender);
        });
        style.add(body, tabs, 14);
        style.add(body, collection, 4);

        fillCollection(collection, tabs);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                query = value.toString();
                fillCollection(collection, tabs);
            }
            @Override public void afterTextChanged(Editable value) {}
        });
    }

    private void fillCollection(LinearLayout body, LibraryFilters tabs) {
        body.removeAllViews();
        LinkedHashMap<String, ArrayList<Chapter>> groups = new LinkedHashMap<>();
        String needle = query.trim().toLowerCase(Locale.ROOT);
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
            if (!chapter.series.toLowerCase(Locale.ROOT).contains(needle)) continue;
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
            if (name.toLowerCase(Locale.ROOT).contains(needle))
                groups.putIfAbsent(name, new ArrayList<>());
        }
        int[] counts = new int[LibraryCategory.values().length];
        Map<String, SeriesState> visible = new LinkedHashMap<>();
        for (Map.Entry<String, ArrayList<Chapter>> entry : groups.entrySet()) {
            String name = entry.getKey();
            SeriesState state = new SeriesState(name, entry.getValue());
            boolean liked = favorite(name);
            for (LibraryCategory category : LibraryCategory.values()) {
                if (category.matches(state.status, liked, state.first != null)) {
                    counts[category.ordinal()]++;
                    if (category == filter) visible.put(name, state);
                }
            }
        }
        for (LibraryCategory category : LibraryCategory.values())
            tabs.setCount(category, counts[category.ordinal()]);
        if (visible.isEmpty()) {
            LinearLayout empty = style.column();
            empty.setPadding(style.dp(20), style.dp(24), style.dp(20), style.dp(24));
            empty.setBackground(style.surface(CARD, 22));
            TextView title = style.label(host.library.isEmpty() && filter == ALL ? "Здесь появится ваша манга"
                : query.trim().isEmpty() ? "В этом списке пока пусто" : "Ничего не найдено", 19, INK, true);
            style.leadingIcon(title, filter.icon, filter.color, 26);
            empty.addView(title);
            if (host.library.isEmpty() && filter == ALL) style.add(empty, style.label("Выберите архивы CBZ или ZIP с изображениями. Чтобы собрать главы в одну серию, импортируйте её папку.", 16, MUTED, false), 10);
            style.add(body, empty, 24);
        } else {
            style.add(body, style.label("Коллекция", 22, INK, true), 20);
            int width = host.getResources().getConfiguration().screenWidthDp;
            int columns = Math.max(2, Math.min(5, (width - 32) / 145));
            LinearLayout shelf = null;
            int slot = 0;
            for (Map.Entry<String, SeriesState> entry : visible.entrySet()) {
                if (slot == 0) {
                    shelf = style.row();
                    shelf.setGravity(Gravity.TOP);
                    style.add(body, shelf, 12);
                }
                String name = entry.getKey();
                View card = coverCard(name, entry.getValue(), () -> {
                    if (filter == FAVORITE) {
                        fillCollection(body, tabs);
                    } else {
                        counts[FAVORITE.ordinal()] += favorite(name) ? 1 : -1;
                        tabs.setCount(FAVORITE, counts[FAVORITE.ordinal()]);
                    }
                });
                addTile(shelf, card, slot++);
                if (slot == columns) slot = 0;
            }
            if (slot > 0) {
                for (; slot < columns; slot++) addTile(shelf, new Space(host), slot);
            }
        }
    }

    private final class SeriesState {
        final Chapter first;
        final int total, read;
        final LibraryCategory status;

        SeriesState(String name, List<Chapter> chapters) {
            total = chapters.size();
            first = total == 0 ? null : chapters.get(0);
            int completed = 0;
            boolean opened = false;
            for (Chapter chapter : chapters) {
                if (host.prefs.getBoolean("read:" + chapter.file, false)) completed++;
                if (!opened && host.prefs.contains("time:" + chapter.file)) opened = true;
            }
            read = completed;
            status = LibraryCategory.resolve(host.prefs.getString("status:" + name, null), total, read, opened);
        }
    }

    private boolean favorite(String name) {
        return host.prefs.getBoolean("favorite:" + name, false);
    }

    private void flipFavorite(String name) {
        host.prefs.edit().putBoolean("favorite:" + name, !favorite(name)).apply();
    }

    private void toggleFavorite(String name) {
        flipFavorite(name);
        show();
    }

    private List<Chapter> chaptersOf(String name) {
        List<Chapter> chapters = new ArrayList<>();
        for (Chapter chapter : host.library) if (chapter.series.equals(name)) chapters.add(chapter);
        return chapters;
    }

    private void statusMenu(String name) {
        List<String> labels = new ArrayList<>();
        for (LibraryCategory status : STATUSES) labels.add(status.label);
        labels.add("Автоматически по прогрессу");
        LibraryCategory manual = savedStatus(host.prefs.getString("status:" + name, null));
        int selected = manual == null ? STATUSES.size() : STATUSES.indexOf(manual);
        ArrayAdapter<String> choices = new ArrayAdapter<String>(host,
                android.R.layout.simple_list_item_single_choice, labels) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                TextView item = (TextView) super.getView(position, recycled, parent);
                LibraryCategory status = position == STATUSES.size() ? null : STATUSES.get(position);
                style.leadingIcon(item, status == null ? "history" : status.icon,
                    status == null ? MUTED : status.color, 22);
                item.setSingleLine(false);
                item.setTextSize(16);
                return item;
            }
        };
        new android.app.AlertDialog.Builder(host).setTitle(name)
            .setSingleChoiceItems(choices, selected, (dialog, index) -> {
                dialog.dismiss();
                android.content.SharedPreferences.Editor edit = host.prefs.edit();
                if (index == STATUSES.size()) edit.remove("status:" + name);
                else edit.putString("status:" + name, STATUSES.get(index).label);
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
            edit.putBoolean("history:" + name, true).putString("status:" + name, FINISHED.label);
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
        else if (remember) filter = FINISHED;
        show();
    }

    private void addTile(LinearLayout shelf, View tile, int slot) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (slot > 0) params.leftMargin = style.dp(10);
        shelf.addView(tile, params);
    }

    private ImageButton favoriteButton(String name, boolean overlay, Runnable action) {
        ImageButton heart = new ImageButton(host);
        heart.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        heart.setPadding(style.dp(13), style.dp(13), style.dp(13), style.dp(13));
        if (overlay) {
            heart.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x40ffffff),
                new android.graphics.drawable.InsetDrawable(style.surface(0xc0151419, 18), style.dp(6)), null));
        }
        updateHeart(heart, name, overlay);
        heart.setOnClickListener(view -> {
            flipFavorite(name);
            updateHeart(heart, name, overlay);
            if (action != null) action.run();
        });
        return heart;
    }

    private void updateHeart(ImageButton heart, String name, boolean overlay) {
        boolean liked = favorite(name);
        if (!overlay) style.accentSurface(heart, FAVORITE.color, liked);
        heart.setSelected(liked);
        heart.setImageDrawable(style.icon(liked ? FAVORITE.icon : "heart_outline", liked ? FAVORITE.color : INK, 22));
        heart.setContentDescription((liked ? "Убрать из любимого, " : "Добавить в любимое, ") + name);
    }

    private View progressLine(int value, int total, int color) {
        View track = new View(host);
        track.setBackgroundColor(0xff423f4b);
        android.graphics.drawable.ClipDrawable fill = new android.graphics.drawable.ClipDrawable(
            new android.graphics.drawable.ColorDrawable(color), Gravity.START,
            android.graphics.drawable.ClipDrawable.HORIZONTAL);
        track.setForeground(fill);
        if (total > 0) fill.setLevel(Math.round(10000f * Math.min(total, value) / total));
        return track;
    }

    private View coverCard(String title, SeriesState series, Runnable onFavorite) {
        LinearLayout tile = style.column();
        tile.setBackground(style.surface(CARD, 14));
        tile.setClipToOutline(true);
        FrameLayout art = new FrameLayout(host);
        ImageView cover = new ImageView(host) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = MeasureSpec.getSize(widthSpec);
                setMeasuredDimension(width, Math.round(width * 1.36f));
            }
        };
        boolean local = series.first != null;
        cover.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[] {local ? DARK : 0xff25423e, CARD}));
        if (local) {
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            loadCover(series.first, cover);
        } else {
            cover.setScaleType(ImageView.ScaleType.CENTER);
            cover.setImageDrawable(style.icon("history", FINISHED.color, 24));
        }
        art.addView(cover, new FrameLayout.LayoutParams(-1, -2));
        art.addView(favoriteButton(title, true, onFavorite),
            new FrameLayout.LayoutParams(style.dp(48), style.dp(48), Gravity.TOP | Gravity.END));
        tile.addView(art, new LinearLayout.LayoutParams(-1, -2));
        if (local && series.read > 0) {
            art.addView(progressLine(series.read, series.total, series.status.color),
                new FrameLayout.LayoutParams(-1, style.dp(3), Gravity.BOTTOM));
        }
        LinearLayout caption = style.column();
        caption.setPadding(style.dp(10), style.dp(9), style.dp(10), style.dp(11));
        TextView name = style.label(title, 15, INK, true);
        name.setLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        caption.addView(name);
        TextView status = style.label(series.status.label, 13, series.status.color, true);
        style.leadingIcon(status, series.status.icon, series.status.color, 16);
        style.add(caption, status, 5);
        String detail = !local ? "Без файлов" : series.read == 0
            ? plural(series.total, "глава", "главы", "глав")
            : "Главы  " + series.read + " / " + series.total;
        style.add(caption, style.label(detail, 12, MUTED, false), 3);
        tile.addView(caption);
        tile.setForeground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x29ffffff), null, style.surface(INK, 14)));
        if (local) {
            tile.setOnClickListener(view -> {
                host.selectedSeries = title;
                show();
            });
            tile.setOnLongClickListener(view -> { seriesMenu(title); return true; });
        } else {
            tile.setOnClickListener(view -> historyMenu(title));
        }
        tile.setFocusable(true);
        return tile;
    }

    private View resumeCard(Chapter chapter) {
        LinearLayout card = style.row();
        card.setBackground(style.surface(CARD, 16));
        card.setClipToOutline(true);
        card.setPadding(style.dp(10), style.dp(10), style.dp(14), style.dp(10));
        ImageView cover = new ImageView(host);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(style.surface(DARK, 10));
        cover.setClipToOutline(true);
        card.addView(cover, new LinearLayout.LayoutParams(style.dp(74), style.dp(100)));
        loadCover(chapter, cover);
        LinearLayout text = style.column();
        text.setPadding(style.dp(14), 0, 0, 0);
        TextView name = style.label(chapter.series, 18, INK, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(name);
        int page = host.prefs.getInt("page:" + chapter.file, 0) + 1;
        int total = host.prefs.getInt("count:" + chapter.file, 0);
        TextView position = style.label(chapterTitle(chapter.title) + " · Стр. " + page
            + (total > 0 ? "/" + total : ""), 13, MUTED, false);
        position.setMaxLines(2);
        position.setEllipsize(TextUtils.TruncateAt.END);
        style.add(text, position, 5);
        if (total > 0) {
            LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, style.dp(4));
            line.topMargin = style.dp(10);
            text.addView(progressLine(page, total, ACCENT), line);
        }
        card.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        card.setForeground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x29ffffff), null, style.surface(INK, 16)));
        card.setOnClickListener(view -> host.open(chapter));
        card.setFocusable(true);
        return card;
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

    private View chapterRow(Chapter chapter) {
        int count = host.prefs.getInt("count:" + chapter.file, 0);
        boolean read = host.prefs.getBoolean("read:" + chapter.file, false);
        String detail = read ? FINISHED.label : count == 0 ? "Открыть главу" : "Страница " +
            (host.prefs.getInt("page:" + chapter.file, 0) + 1) + " из " + count;
        LinearLayout card = style.row();
        card.setPadding(style.dp(16), style.dp(12), style.dp(12), style.dp(12));
        card.setBackground(style.surface(CARD, 12));
        LinearLayout text = style.column();
        text.addView(style.label(chapterTitle(chapter.title), 17, INK, true));
        LibraryCategory state = read ? FINISHED : READING;
        TextView info = style.label(detail, 13, count == 0 && !read ? MUTED : state.color, false);
        if (read || count > 0) style.leadingIcon(info, state.icon, state.color, 16);
        style.add(text, info, 4);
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
            .setItems(new String[]{"Сортировка", "Экспорт прогресса", "Импорт прогресса", "Все метки"}, (dialog, option) -> {
                if (option == 3) { host.pins.show(null); return; }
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
