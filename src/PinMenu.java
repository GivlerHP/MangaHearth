package com.local.mangareader;

import android.app.AlertDialog;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.zip.ZipFile;
import java.io.IOException;

final class PinMenu {
    private final ReaderActivity host;
    private boolean hidden;

    PinMenu(ReaderActivity host) {
        this.host = host;
    }

    private List<Pin> all() {
        List<Pin> pins = new ArrayList<>();
        for (Map.Entry<String, ?> entry : host.prefs.getAll().entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith("pin:") && !key.startsWith("bookmark:")) continue;
            Pin pin = Pin.parse(key, entry.getValue());
            if (pin != null) pins.add(pin);
        }
        return pins;
    }

    void refresh() {
        hidden = host.prefs.getBoolean("hidePins", false);
        if (host.current == null || host.pageProgress == null) return;
        List<Pin> marks = new ArrayList<>();
        if (!hidden) {
            for (Pin pin : all()) {
                if (pin.file.equals(host.current.file)) marks.add(pin);
            }
        }
        host.pageProgress.setPins(marks);
    }

    String visibilityAction() {
        return hidden ? "Показать метки на шкале" : "Скрыть метки на шкале";
    }

    void toggle() {
        host.prefs.edit().putBoolean("hidePins", !hidden).apply();
        refresh();
    }

    void addButton(LinearLayout bar) {
        TextView button = host.style.button("📌", false, () -> addHere(false));
        button.setContentDescription("Поставить метку. Удерживайте для настройки");
        button.setOnLongClickListener(view -> {
            addHere(true);
            return true;
        });
        bar.addView(button);
        refresh();
    }

    private void addHere(boolean configure) {
        if (host.entering || host.seeking) return;
        if (host.strip != null) host.strip.pinCenter(configure);
        else if (host.pager != null) host.pager.pinCenter(configure);
    }

    void place(int page, float x, float y, boolean configure) {
        if (host.current == null || host.entering) return;
        Pin pin = Pin.create(host.current.file, page, Math.max(0, Math.min(1, x)), Math.max(0, Math.min(1, y)));
        if (configure) edit(pin, false);
        else save(pin);
    }

    void showGroup(PinGroup group) {
        if (host.current == null) return;
        showList("Метки главы", Collections.singletonMap(host.current.file, host.current),
            group.pins, false);
    }

    private void save(Pin pin) {
        android.content.SharedPreferences.Editor editor = host.prefs.edit();
        if (Bookmark.validKey(pin.key)) {
            editor.remove(pin.key);
            pin = Pin.create(pin.file, pin.page, pin.x, pin.y).edit(pin.category, pin.title, pin.note);
        }
        editor.putString(pin.key, pin.encode()).apply();
        refresh();
        if (hidden || host.fullscreen || host.pageProgress == null) host.toast("Метка сохранена");
        else host.pageProgress.announceForAccessibility("Метка сохранена");
    }

    private void edit(Pin pin, boolean existing) {
        if (activeList != null) activeList.dismiss();
        LinearLayout body = host.style.column();
        int pad = host.style.dp(18);
        body.setPadding(pad, 0, pad, pad);
        EditText title = new EditText(host);
        title.setSingleLine(true);
        title.setHint("Название (необязательно)");
        title.setText(pin.title);
        body.addView(title);
        EditText note = new EditText(host);
        note.setHint("Комментарий (необязательно)");
        note.setMinLines(2);
        note.setMaxLines(5);
        note.setText(pin.note);
        body.addView(note);
        RadioGroup options = new RadioGroup(host);
        for (int i = 0; i < Pin.CATEGORIES.length; i++) {
            RadioButton option = new RadioButton(host);
            option.setId(View.generateViewId());
            option.setText(Pin.CATEGORIES[i]);
            option.setTextColor(Pin.COLORS[i]);
            option.setButtonTintList(android.content.res.ColorStateList.valueOf(Pin.COLORS[i]));
            options.addView(option);
            if (i == pin.category) options.check(option.getId());
        }
        body.addView(options);
        ScrollView scroll = new ScrollView(host);
        scroll.addView(body);
        AlertDialog.Builder dialog = new AlertDialog.Builder(host)
            .setTitle("Метка · Стр. " + (pin.page + 1)).setView(scroll)
            .setPositiveButton("Сохранить", (d, which) -> {
                int index = options.indexOfChild(options.findViewById(options.getCheckedRadioButtonId()));
                save(pin.edit(index, title.getText().toString().trim(), note.getText().toString().trim()));
            }).setNegativeButton("Отмена", null);
        if (existing) dialog.setNeutralButton("Удалить", (d, which) ->
            new AlertDialog.Builder(host).setTitle("Удалить метку?")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (confirm, button) -> {
                    host.prefs.edit().remove(pin.key).apply();
                    refresh();
                }).show());
        dialog.show();
    }

    void show(String series) {
        Map<String, Chapter> chapters = new LinkedHashMap<>();
        for (Chapter chapter : host.library)
            if (series == null || series.equals(chapter.series)) chapters.put(chapter.file, chapter);
        List<Pin> items = all();
        items.removeIf(pin -> !chapters.containsKey(pin.file));
        List<String> order = new ArrayList<>(chapters.keySet());
        items.sort(Comparator.comparingInt((Pin p) -> order.indexOf(p.file))
            .thenComparingInt(p -> p.page).thenComparingDouble(p -> p.y));
        showList(series == null ? "Все метки" : "Метки серии", chapters, items, series == null);
    }

    private void showList(String title, Map<String, Chapter> chapters, List<Pin> items, boolean includeSeries) {
        AlertDialog.Builder builder = new AlertDialog.Builder(host)
            .setTitle(title).setNegativeButton("Закрыть", null);
        if (items.isEmpty()) {
            builder.setMessage("Нажмите 📌 для быстрой метки или удерживайте нужное место на странице.").show();
            return;
        }
        ArrayAdapter<Pin> adapter = new ArrayAdapter<Pin>(host, android.R.layout.simple_list_item_1, items) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                Pin pin = items.get(position);
                Chapter chapter = chapters.get(pin.file);
                LinearLayout row = host.style.row();
                int pad = host.style.dp(10);
                row.setPadding(pad, pad, pad, pad);
                ImageView image = new ImageView(host);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setBackgroundColor(ReaderStyle.CARD);
                row.addView(image, new LinearLayout.LayoutParams(host.style.dp(64), host.style.dp(76)));
                thumbnail(chapter, pin, image);
                LinearLayout text = host.style.column();
                text.setPadding(pad, 0, 0, 0);
                String label = pin.title.isEmpty() ? Pin.CATEGORIES[pin.category] : pin.title;
                text.addView(host.style.label(label, 16, Pin.COLORS[pin.category], true));
                String location = ArchivePages.chapterTitle(chapter.title) + " · Стр. " + (pin.page + 1);
                if (includeSeries) location = chapter.series + "\n" + location;
                text.addView(host.style.label(location, 13, ReaderStyle.MUTED, false));
                if (!pin.note.isEmpty()) {
                    TextView note = host.style.label(pin.note, 14, ReaderStyle.INK, false);
                    note.setMaxLines(3);
                    note.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    text.addView(note);
                }
                row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
                TextView more = host.style.button("⋯", false, () -> edit(pin, true));
                more.setFocusable(false);
                more.setContentDescription("Изменить метку");
                row.addView(more);
                return row;
            }
        };
        AlertDialog dialog = builder.setAdapter(adapter, (d, index) -> {
            Pin pin = items.get(index);
            host.open(chapters.get(pin.file), pin);
        }).create();
        dialog.show();
        activeList = dialog;
        dialog.setOnDismissListener(d -> { if (activeList == dialog) activeList = null; });
    }

    private AlertDialog activeList;

    private void thumbnail(Chapter chapter, Pin pin, ImageView image) {
        image.post(() -> {
            if (!image.isAttachedToWindow() || host.isDestroyed()) return;
            host.covers.submit(() -> {
                try (ZipFile zip = host.archive(chapter)) {
                    List<Page> pages = new ArrayList<>();
                    for (String name : ArchivePages.names(zip)) {
                        BitmapFactory.Options size = ArchivePages.bounds(zip, name);
                        if (size.outWidth <= 0 || size.outHeight <= 0) continue;
                        Page.append(pages, name, size.outWidth, size.outHeight, 0);
                        if (pages.size() > pin.page) break;
                    }
                    if (pin.page >= pages.size()) return;
                    Bitmap bitmap = ArchivePages.decodePage(zip, pages.get(pin.page), 180);
                    if (bitmap == null) return;
                    int side = Math.max(1, Math.min(bitmap.getWidth(), bitmap.getHeight()) / 2);
                    int left = Math.max(0, Math.min(bitmap.getWidth() - side, (int)(bitmap.getWidth() * pin.x) - side / 2));
                    int top = Math.max(0, Math.min(bitmap.getHeight() - side, (int)(bitmap.getHeight() * pin.y) - side / 2));
                    Bitmap crop = Bitmap.createBitmap(bitmap, left, top, side, side);
                    Bitmap preview = Bitmap.createScaledBitmap(crop, 160, 160, true);
                    host.runOnUiThread(() -> {
                        if (image.isAttachedToWindow()) image.setImageBitmap(preview);
                    });
                } catch (IOException | IllegalArgumentException ignored) {}
            });
        });
    }
}
