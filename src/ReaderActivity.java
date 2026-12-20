package com.local.mangareader;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.view.*;
import android.widget.*;
import static com.local.mangareader.ReaderStyle.*;
import static com.local.mangareader.ArchivePages.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

public class ReaderActivity extends Activity {
    final ExecutorService imports = Executors.newSingleThreadExecutor();
    final ExecutorService images = Executors.newFixedThreadPool(2);
    final ExecutorService covers = Executors.newSingleThreadExecutor();
    final ExecutorService scans = Executors.newSingleThreadExecutor();
    final ArrayList<Chapter> library = new ArrayList<>();
    SharedPreferences prefs;
    LinearLayout root;
    StripReader strip;
    TextView pageLabel;
    Chapter current, resume;
    String selectedSeries;
    int page;
    volatile int generation;
    final Handler positionHandler = new Handler(Looper.getMainLooper());
    final Runnable savePosition = this::persist;
    int savedOffset;
    boolean continuous, entering, importing, repairing, rtl, fullscreen;
    TextView importStatus;
    LinearLayout readerBar, chapterControls;
    PagePager pager;
    ChapterProgress pageProgress;
    boolean seeking;
    static final int BACKUP_EXPORT = 3, BACKUP_IMPORT = 4;

    final PinMenu pins = new PinMenu(this);
    final ReaderStyle style = new ReaderStyle(this);
    final LibraryScreen libraryScreen = new LibraryScreen(this, style);
    ArchiveImporter importer;
    ArrayList<Page> pages = new ArrayList<>();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        prefs = getSharedPreferences("reader", MODE_PRIVATE);
        importer = new ArchiveImporter(getApplicationContext(), prefs, name -> runOnUiThread(() -> {
            if (importStatus != null) importStatus.setText("Импорт · " + name);
        }));
        File[] files = getFilesDir().listFiles((dir, name) -> name.endsWith(".cbz"));
        if (files != null) for (File file : files) {
            if (prefs.getBoolean("expanded:" + file.getName(), false)) continue;
            String title = prefs.getString("title:" + file.getName(), file.getName());
            library.add(new Chapter(file.getName(), title, prefs.getString("series:" + file.getName(), title)));
        }
        sortLibrary();
        String last = prefs.getString("resume", "");
        for (Chapter chapter : library) if (chapter.file.equals(last)) resume = chapter;
        continuous = prefs.getBoolean("continuous", true);
        showLibrary();
        repairLegacyImports();
    }

    void repairLegacyImports() {
        ArrayList<Chapter> candidates = new ArrayList<>(library);
        if (candidates.isEmpty()) return;
        repairing = true;
        importing = true;
        showLibrary();
        imports.submit(() -> {
            ArrayList<Chapter> added = new ArrayList<>();
            ArrayList<Chapter> expanded = new ArrayList<>();
            importer.importErrors.clear();
            for (Chapter chapter : candidates) {
                if (prefs.getBoolean("archiveChecked:" + chapter.file, false)) continue;
                try (ZipFile zip = archive(chapter)) {
                    List<ZipEntry> members = chapterEntries(zip);
                    if (members.isEmpty()) {
                        prefs.edit().putBoolean("archiveChecked:" + chapter.file, true).apply();
                        continue;
                    }
                    int errors = importer.importMembers(zip, members, chapter.title, added);
                    if (errors == 0) {
                        prefs.edit().putBoolean("expanded:" + chapter.file, true)
                            .putBoolean("archiveChecked:" + chapter.file, true).apply();
                        expanded.add(chapter);
                    }
                } catch (IOException ignored) {}
            }
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                library.removeAll(expanded);
                library.addAll(added);
                sortLibrary();
                if (expanded.contains(resume)) {
                    prefs.edit().remove("resume").apply();
                }
                updateResume();
                importing = false;
                repairing = false;
                if (current == null) showLibrary();
                if (!expanded.isEmpty()) toast("Архив восстановлен. Отдельные главы появились в библиотеке.");
                else if (!importer.importErrors.isEmpty()) toast("Не все главы удалось восстановить. Попробуйте повторить импорт ZIP.");
            });
        });
    }

    void screen(int color) {
        root = style.column();
        root.setBackgroundColor(color);
        setContentView(root);
    }

    void showLibrary() {
        libraryScreen.show();
    }

    void leaveReader() {
        generation++;
        current = null;
        fullscreen = false;
        setFullscreen(false);
        readerBar = null;
        pager = null;
        pageProgress = null;
        seeking = false;
        chapterControls = null;
        strip = null;
        screen(BG);
    }

    void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    void transferProgress(Uri uri, boolean export) {
        imports.submit(() -> {
            try {
                ProgressBackup.transfer(getContentResolver(), prefs, uri, export);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    updateResume();
                    if (current == null) showLibrary();
                    toast(export ? "Прогресс экспортирован" : "Прогресс восстановлен. При необходимости добавьте исходные архивы.");
                });
            } catch (Exception e) {
                runOnUiThread(() -> toast(export ? "Не удалось сохранить файл прогресса" : "Не удалось прочитать файл прогресса"));
            }
        });
    }

    void updateResume() {
        resume = null;
        String last = prefs.getString("resume", "");
        for (Chapter chapter : library) if (chapter.file.equals(last)) resume = chapter;
    }

    void choose(boolean folder) {
        if (importing) return;
        Intent intent = new Intent(folder ? Intent.ACTION_OPEN_DOCUMENT_TREE : Intent.ACTION_OPEN_DOCUMENT);
        if (!folder) {
            intent.setType("*/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        startActivityForResult(intent, folder ? 2 : 1);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || importing) return;
        if (request == BACKUP_EXPORT || request == BACKUP_IMPORT) {
            if (data.getData() != null) transferProgress(data.getData(), request == BACKUP_EXPORT);
            return;
        }
        importing = true;
        showLibrary();
        imports.submit(() -> {
            importer.importErrors.clear();
            ArrayList<Chapter> added = new ArrayList<>();
            int failed = 0;
            try {
                if (request == 2) {
                    Uri tree = data.getData();
                    String id = DocumentsContract.getTreeDocumentId(tree);
                    Uri document = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                    failed = importer.importTree(tree, id, importer.display(document), added);
                } else {
                    ClipData clip = data.getClipData();
                    if (clip == null) failed = importer.addFile(data.getData(), null, null, added);
                    else for (int i = 0; i < clip.getItemCount(); i++)
                        failed += importer.addFile(clip.getItemAt(i).getUri(), null, null, added);
                }
            } catch (Exception e) {
                failed++;
            }
            final int errors = failed;
            final String diagnostics = android.text.TextUtils.join("\n", importer.importErrors);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                library.addAll(added);
                sortLibrary();
                updateResume();
                importing = false;
                if (current == null) showLibrary();
                String message = added.isEmpty() && errors == 0 ? "Новых архивов нет" :
                    "Добавлено: " + added.size() + (errors == 0 ? "" : "  ·  Не открылись: " + errors);
                if (errors == 0) toast(message);
                else new android.app.AlertDialog.Builder(this).setTitle(message)
                    .setMessage(diagnostics.isEmpty() ? "Проверьте доступ к файлам и свободное место." : diagnostics)
                    .setPositiveButton("OK", null).show();
            });
        });
    }

    void sortLibrary() {
        library.sort((a, b) -> {
            int group = a.series.compareToIgnoreCase(b.series);
            return group == 0 ? natural(a.title, b.title) : group;
        });
    }

    ZipFile archive(Chapter chapter) throws IOException {
        return new ZipFile(new File(getFilesDir(), chapter.file));
    }

    void open(Chapter chapter) {
        open(chapter, null);
    }

    private void leavePage() {
        persist();
        showLibrary();
    }

    void open(Chapter chapter, Pin pin) {
        if (repairing) {
            toast("Дождитесь проверки архивов");
            return;
        }
        persist();
        libraryScreen.suspend();
        current = chapter;
        selectedSeries = chapter.series;
        continuous = prefs.getBoolean("mode:" + chapter.series, prefs.getBoolean("continuous", true));
        rtl = prefs.getBoolean("rtl:" + chapter.series, true);
        entering = true;
        pages = new ArrayList<>();
        int ticket = ++generation;
        screen(BG);
        style.add(root, style.button("‹  Назад", false, this::leavePage), 8);
        TextView loading = style.label("Открываю главу…", 18, MUTED, false);
        loading.setGravity(Gravity.CENTER);
        root.addView(loading, new LinearLayout.LayoutParams(-1, 0, 1));
        scans.submit(() -> {
            ArrayList<Page> result = new ArrayList<>();
            try (ZipFile zip = archive(chapter)) {
                int sourceIndex = 0;
                for (String name : names(zip)) {
                    BitmapFactory.Options size = bounds(zip, name);
                    if (size.outWidth > 0 && size.outHeight > 0)
                        Page.append(result, name, size.outWidth, size.outHeight, sourceIndex++);
                }
            } catch (IOException ignored) {}
            runOnUiThread(() -> {
                if (ticket != generation) return;
                if (result.isEmpty()) {
                    loading.setText("В архиве нет читаемых страниц");
                    return;
                }
                pages = result;
                resume = chapter;
                int width = getResources().getDisplayMetrics().widthPixels;
                if (pin != null) {
                    page = pin.targetPage(pages.size());
                    savedOffset = pin.scrollOffset(pages.get(page), width, 0);
                } else {
                    page = Math.max(0, Math.min(pages.size() - 1, prefs.getInt("page:" + chapter.file, 0)));
                    savedOffset = prefs.getInt("offset:" + chapter.file, 0);
                    int previousCount = prefs.getInt("count:" + chapter.file, 0);
                    if (previousCount != pages.size() && pages.size() > pages.get(pages.size() - 1).sourceIndex + 1) {
                        page = Page.fromOriginal(pages, page, savedOffset, width);
                        savedOffset = Math.max(0, savedOffset - pages.get(page).screenTop(width));
                    }
                }
                prefs.edit().putInt("page:" + chapter.file, page).putInt("offset:" + chapter.file, savedOffset)
                    .putInt("count:" + chapter.file, pages.size()).putString("resume", chapter.file)
                    .putLong("time:" + chapter.file, System.currentTimeMillis()).apply();
                renderReader(pin);
            });
        });
    }

    private void renderReader(Pin initialPin) {
        int ticket = ++generation;
        entering = true;
        strip = null;
        screen(0xff0b0a0f);
        LinearLayout bar = style.row();
        readerBar = bar;
        pager = null;
        pageProgress = null;
        seeking = false;
        chapterControls = null;
        bar.setBackgroundColor(BG);
        bar.setPadding(style.dp(8), style.dp(5), style.dp(8), style.dp(5));
        TextView back = style.button("‹", false, this::leavePage);
        back.setContentDescription("Вернуться в библиотеку");
        bar.addView(back);
        LinearLayout text = style.column();
        LinearLayout.LayoutParams info = new LinearLayout.LayoutParams(0, -2, 1);
        info.leftMargin = style.dp(10);
        info.rightMargin = style.dp(8);
        bar.addView(text, info);
        TextView title = style.label(chapterTitle(current.title), 16, INK, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(title);
        pageLabel = style.label("", 12, ACCENT, true);
        text.addView(pageLabel);
        text.setOnClickListener(v -> chapterPicker());
        text.setContentDescription("Выбрать главу. " + current.series + ". " + chapterTitle(current.title));
        TextView menu = style.button("⋯", true, this::readerMenu);
        menu.setContentDescription("Настройки чтения");
        bar.addView(menu);
        root.addView(bar);
        updateLabel();

        if (continuous) buildScroll(ticket, initialPin);
        else buildPager(ticket);
        addChapterControls();
        setFullscreen(fullscreen);
    }

    void setFullscreen(boolean enabled) {
        getWindow().getDecorView().setSystemUiVisibility(enabled
            ? View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION : 0);
        if (readerBar != null) readerBar.setVisibility(enabled ? View.GONE : View.VISIBLE);
        if (chapterControls != null) chapterControls.setVisibility(enabled ? View.GONE : View.VISIBLE);
    }

    void toggleFullscreen() {
        fullscreen = !fullscreen;
        setFullscreen(fullscreen);
    }

    void addChapterControls() {
        chapterControls = style.column();
        chapterControls.setBackgroundColor(BG);
        chapterControls.setPadding(style.dp(12), style.dp(3), style.dp(12), style.dp(8));
        pageProgress = new ChapterProgress(this);
        pageProgress.setMax(pages.size() - 1);
        pageProgress.setProgress(page);
        pageProgress.setContentDescription("Перейти к странице");
        pageProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        pageProgress.setThumbTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        pageProgress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar control, int value, boolean fromUser) {
                if (!fromUser) return;
                if (seeking) showPageNumber(value);
                else jumpToPage(value);
            }
            @Override public void onStartTrackingTouch(SeekBar control) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar control) {
                seeking = false;
                jumpToPage(control.getProgress());
                updateLabel();
            }
        });
        LinearLayout navigation = style.row();
        if (!continuous) navigation.addView(pageArrow("←", rtl ? 1 : -1));
        navigation.addView(pageProgress, new LinearLayout.LayoutParams(0, style.dp(56), 1));
        if (!continuous) navigation.addView(pageArrow("→", rtl ? -1 : 1));
        pins.addButton(navigation);
        chapterControls.addView(navigation);
        LinearLayout links = style.row();
        links.addView(chapterArrow("‹", "Предыдущая глава", -1));
        TextView list = style.button("Главы", false, this::chapterPicker);
        LinearLayout.LayoutParams middle = new LinearLayout.LayoutParams(0, -2, 1);
        middle.setMargins(style.dp(8), 0, style.dp(8), 0);
        links.addView(list, middle);
        links.addView(chapterArrow("›", "Следующая глава", 1));
        chapterControls.addView(links);
        root.addView(chapterControls);
    }

    TextView pageArrow(String symbol, int direction) {
        TextView button = style.button(symbol, false, () -> pager.step(direction));
        button.setContentDescription(direction < 0 ? "Предыдущая страница" : "Следующая страница");
        button.setMinWidth(style.dp(48));
        return button;
    }

    TextView chapterArrow(String symbol, String description, int direction) {
        Chapter target = neighbor(direction);
        TextView arrow = style.button(symbol, target != null, () -> {
            if (target != null) open(target);
        });
        arrow.setEnabled(target != null);
        arrow.setAlpha(target == null ? .4f : 1f);
        arrow.setTextSize(22);
        arrow.setMinWidth(style.dp(52));
        arrow.setContentDescription(description);
        return arrow;
    }

    void chapterPicker() {
        ArrayList<Chapter> series = new ArrayList<>();
        ArrayList<String> titles = new ArrayList<>();
        for (Chapter chapter : library) {
            if (!chapter.series.equals(current.series)) continue;
            series.add(chapter);
            titles.add(chapterTitle(chapter.title));
        }
        int index = series.indexOf(current);
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
            .setTitle(current.series)
            .setSingleChoiceItems(titles.toArray(new String[0]), index, (picker, choice) -> {
                picker.dismiss();
                if (choice != index) open(series.get(choice));
            }).create();
        dialog.show();
        if (index >= 0) dialog.getListView().setSelection(index);
    }

    void readerMenu() {
        String[] modes = {"Вертикальная лента", "Страницы справа налево", "Страницы слева направо",
            "Перейти к странице", "Полноэкранный режим", "Метки серии", pins.visibilityAction()};
        new android.app.AlertDialog.Builder(this).setTitle("Чтение · " + current.series)
            .setItems(modes, (dialog, index) -> {
                if (index == 6) { pins.toggle(); return; }
                if (index == 5) { pins.show(current.series); return; }
                if (index == 3) { pagePicker(); return; }
                if (index == 4) { toggleFullscreen(); return; }
                persist();
                continuous = index == 0;
                if (!continuous) rtl = index == 1;
                prefs.edit().putBoolean("mode:" + current.series, continuous)
                    .putBoolean("rtl:" + current.series, rtl).apply();
                renderReader(null);
            }).show();
    }

    void pagePicker() {
        if (pages.isEmpty()) return;
        NumberPicker picker = new NumberPicker(this);
        picker.setMinValue(1);
        picker.setMaxValue(pages.size());
        picker.setValue(page + 1);
        picker.setWrapSelectorWheel(false);
        new android.app.AlertDialog.Builder(this).setTitle("Перейти к странице").setView(picker)
            .setNegativeButton("Отмена", null).setPositiveButton("Открыть", (dialog, option) -> {
                picker.clearFocus();
                jumpToPage(picker.getValue() - 1);
            }).show();
    }

    private void buildScroll(int ticket, Pin initialPin) {
        Chapter next = neighbor(1);
        strip = new StripReader(this, pages, page, savedOffset, initialPin, index -> {
            StripReader target = strip;
            loadBitmap(ticket, index, Math.min(2400, target.getWidth() * 2),
                bitmap -> target.deliver(index, bitmap));
        }, (index, offset) -> {
            page = index;
            savedOffset = offset;
            entering = false;
            updateLabel();
            positionHandler.removeCallbacks(savePosition);
            positionHandler.postDelayed(savePosition, 220);
        }, this::toggleFullscreen, next == null ? "Завершить главу" : "Следующая глава  ›", () -> {
            prefs.edit().putBoolean("read:" + current.file, true).apply();
            if (next != null) open(next);
            else {
                persist();
                showLibrary();
            }
        });
        strip.pins = pins;
        root.addView(strip, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    void buildPager(int ticket) {
        pager = new PagePager(this, pages, page, rtl, index -> {
            PagePager target = pager;
            int width = Math.min(2400, getResources().getDisplayMetrics().widthPixels * 2);
            loadBitmap(ticket, index, width, targetBitmap -> target.deliver(index, targetBitmap));
        }, index -> {
            page = index;
            savedOffset = 0;
            if (page == pages.size() - 1) prefs.edit().putBoolean("read:" + current.file, true).apply();
            updateLabel();
            persist();
        }, this::toggleFullscreen);
        pager.pins = pins;
        root.addView(pager, new LinearLayout.LayoutParams(-1, 0, 1));
        pager.prefetch();
        entering = false;
        persist();
    }

    void loadBitmap(int ticket, int index, int width, java.util.function.Consumer<Bitmap> onLoaded) {
        Chapter chapter = current;
        Page entry = pages.get(index);
        images.submit(() -> {
            if (ticket != generation) return;
            Bitmap bitmap = null;
            try (ZipFile zip = archive(chapter)) {
                bitmap = decodePage(zip, entry, Math.max(1, width));
            } catch (IOException | IllegalArgumentException ignored) {}
            Bitmap result = bitmap;
            runOnUiThread(() -> {
                if (ticket == generation) onLoaded.accept(result);
            });
        });
    }

    void jumpToPage(int target) {
        if (entering) return;
        if (pager != null) {
            pager.jump(target);
        } else if (strip != null) {
            strip.jump(target);
        }
    }

    Chapter neighbor(int direction) {
        int currentIndex = library.indexOf(current);
        if (currentIndex < 0) return null;
        int index = currentIndex + direction;
        if (index < 0 || index >= library.size()) return null;
        Chapter chapter = library.get(index);
        return chapter.series.equals(current.series) ? chapter : null;
    }

    void updateLabel() {
        if (seeking) return;
        showPageNumber(page);
        if (pageProgress != null && pageProgress.getProgress() != page) pageProgress.setProgress(page);
    }

    void showPageNumber(int index) {
        pageLabel.setText("Страница " + (index + 1) + " из " + pages.size());
    }

    void persist() {
        positionHandler.removeCallbacks(savePosition);
        if (current == null || entering || pages.isEmpty()) return;
        prefs.edit().putInt("page:" + current.file, page)
            .putInt("offset:" + current.file, savedOffset)
            .putString("resume", current.file).apply();
    }

    @Override protected void onDestroy() {
        generation++;
        libraryScreen.suspend();
        positionHandler.removeCallbacks(savePosition);
        scans.shutdownNow();
        images.shutdownNow();
        covers.shutdownNow();
        imports.shutdown();
        super.onDestroy();
    }

    @Override protected void onPause() {
        persist();
        super.onPause();
    }

    @Override public void onBackPressed() {
        if (fullscreen) {
            toggleFullscreen();
        } else if (current != null) {
            leavePage();
        } else if (selectedSeries != null) {
            selectedSeries = null;
            showLibrary();
        } else super.onBackPressed();
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (current == null) showLibrary();
    }
}
