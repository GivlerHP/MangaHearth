package com.local.mangareader;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public final class ReaderTests {
    private static int passed;

    public static void main(String[] args) throws IOException {
        check("Standalone CBZ and image-only ZIP stay single chapters", ReaderTests::standalone);
        check("ZIP with a cover and nested archives dispatches each chapter", ReaderTests::collection);
        check("Root chapters and multiple series folders are routed correctly", ReaderTests::collectionNames);
        check("Legacy imports stored with CBZ extension can be expanded", ReaderTests::legacyCollection);
        check("Reading progress keys exclude unrelated preferences", ReaderTests::progressKeys);
        check("Chapter and page numbers sort numerically", ReaderTests::pageOrder);
        check("Tall pages retain full width and restore the original position", ReaderTests::tallPages);
        check("Bookmark comments and positions survive serialization", ReaderTests::bookmarks);
        if (args.length > 0) check("Series ZIP dispatches all nested CBZ files", () -> realCollection(args[0]));
        System.out.printf("%d tests passed%n", passed);
    }

    interface Test { void run() throws IOException; }

    private static void check(String name, Test test) throws IOException {
        test.run();
        System.out.println("PASS " + name);
        passed++;
    }

    private static void expect(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }

    private static byte[] fixture(Object... entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (int i = 0; i < entries.length; i += 2) {
                zip.putNextEntry(new ZipEntry((String) entries[i]));
                zip.write((byte[]) entries[i + 1]);
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    interface ArchiveCheck { void run(ZipFile zip) throws IOException; }

    private static void withZip(byte[] data, ArchiveCheck check) throws IOException {
        Path file = Files.createTempFile("manga-reader-test-", ".zip");
        try {
            Files.write(file, data);
            try (ZipFile zip = new ZipFile(file.toFile())) {
                check.run(zip);
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void standalone() throws IOException {
        withZip(fixture("001.jpg", new byte[]{1}, "pages/002.png", new byte[]{2}),
            zip -> expect(0, ArchivePages.chapterEntries(zip).size()));
    }

    private static void collection() throws IOException {
        byte[] chapter = fixture("001.jpg", new byte[]{1});
        withZip(fixture("Cover.jpg", new byte[]{1}, "MangaReader.apk", new byte[]{2},
            "Devils Line/Ch 10.cbz", chapter, "Devils Line/Ch 2.CBZ", chapter,
            "__MACOSX/._Ch 2.cbz", new byte[]{3}, "Devils Line/empty.cbz/", new byte[0]), zip -> {
                List<String> imported = new ArrayList<>();
                int errors = ArchivePages.importCollection(ArchivePages.chapterEntries(zip), "Bundle",
                    (entry, filename, series) -> {
                        imported.add(series + "/" + filename);
                        return filename.equals("Ch 2.CBZ") ? 1 : 0;
                    });
                expect(Arrays.asList("Devils Line/Ch 2.CBZ", "Devils Line/Ch 10.cbz"), imported);
                expect(1, errors);
            });
    }

    private static void collectionNames() throws IOException {
        byte[] chapter = fixture("001.jpg", new byte[]{1});
        withZip(fixture("Ch 1.cbz", chapter, "Series A/Vol 01/Ch 1.cbz", chapter,
            "Series B\\Ch 2.zip", chapter), zip -> {
                List<String> imported = new ArrayList<>();
                expect(0, ArchivePages.importCollection(ArchivePages.chapterEntries(zip), "Bundle",
                    (entry, filename, series) -> { imported.add(series + "/" + filename); return 0; }));
                expect(Arrays.asList("Bundle/Ch 1.cbz", "Series A/Ch 1.cbz", "Series B/Ch 2.zip"), imported);
            });
    }

    private static void legacyCollection() throws IOException {
        byte[] chapter = fixture("001.jpg", new byte[]{1});
        Path legacy = Files.createTempFile("legacy-library-", ".cbz");
        try {
            Files.write(legacy, fixture("Cover.jpg", new byte[]{1}, "Devils Line/Ch 1.cbz", chapter));
            byte[] original = Files.readAllBytes(legacy);
            try (ZipFile zip = new ZipFile(legacy.toFile())) {
                List<String> recovered = new ArrayList<>();
                expect(0, ArchivePages.importCollection(ArchivePages.chapterEntries(zip), "Old title",
                    (entry, filename, series) -> { recovered.add(series + "/" + filename); return 0; }));
                expect(Collections.singletonList("Devils Line/Ch 1.cbz"), recovered);
                expect("Глава 1", ArchivePages.chapterTitle("Vol 01 - Ch 001.00"));
                expect("Глава 66.5", ArchivePages.chapterTitle("Vol 13 - Ch 066.50"));
            }
            expect(true, Arrays.equals(original, Files.readAllBytes(legacy)));
        } finally {
            Files.deleteIfExists(legacy);
        }
    }

    private static void progressKeys() {
        String chapter = String.join("", Collections.nCopies(64, "a")) + ".cbz";
        for (String prefix : Arrays.asList("page:", "offset:", "count:", "read:", "time:"))
            expect(true, ProgressBackup.progressKey(prefix + chapter));
        expect(true, ProgressBackup.progressKey("resume"));
        expect(true, ProgressBackup.progressKey("mode:Devils Line"));
        expect(true, ProgressBackup.progressKey("rtl:Devils Line"));
        expect(true, ProgressBackup.progressKey("status:Noragami"));
        expect(true, ProgressBackup.progressKey("favorite:Noragami"));
        expect(true, ProgressBackup.progressKey("history:Noragami"));
        expect(false, ProgressBackup.progressKey("title:" + chapter));
        expect(false, ProgressBackup.progressKey("page:../test.cbz"));
    }

    private static void pageOrder() {
        List<String> filenames = new ArrayList<>(Arrays.asList("page10.png", "page2.png", "page1.png"));
        filenames.sort(ArchivePages::natural);
        expect(Arrays.asList("page1.png", "page2.png", "page10.png"), filenames);
        expect(true, ArchivePages.CHAPTER.matcher("Vol 01 - Ch 001.00").matches());
    }

    private static void bookmarks() {
        String file = String.join("", Collections.nCopies(64, "a")) + ".cbz";
        String key = Bookmark.key(file, 12);
        expect(true, ProgressBackup.progressKey(key));
        Bookmark original = new Bookmark(12, .375f, "Важная сцена\nГерои поцеловались");
        Bookmark restored = Bookmark.parse(key, original.encode());
        expect(12, restored.page);
        expect(original.fraction, restored.fraction);
        expect(original.comment, restored.comment);
        expect("", Bookmark.parse(Bookmark.key(file, 0), "0\n").comment);
        expect(false, ProgressBackup.progressKey(Bookmark.key("../file", 0)));
        expect(true, Bookmark.parse(key, "NaN\n") == null);
        expect(true, Bookmark.parse(key, "2\n") == null);
    }

    private static void tallPages() {
        List<Page> pages = new ArrayList<>();
        Page.append(pages, "001.png", 720, 27529, 0);
        int bottom = 0;
        for (Page part : pages) {
            expect(bottom, part.top);
            expect(720, part.width);
            expect(true, part.height * part.width <= 3_000_000);
            bottom += part.height;
        }
        expect(27529, bottom);
        int next = pages.size();
        Page.append(pages, "002.jpg", 750, 358, 1);
        expect(next + 1, pages.size());
        expect(next, Page.fromOriginal(pages, 1, 0, 1080));
        expect(3, Page.fromOriginal(pages, 0, pages.get(3).screenTop(1080) + 5, 1080));
    }

    private static void realCollection(String path) throws IOException {
        try (ZipFile zip = new ZipFile(path)) {
            String expectedSeries = zip.stream().map(ZipEntry::getName)
                .filter(name -> name.contains("/") && name.endsWith(".cbz"))
                .findFirst().orElseThrow(() -> new AssertionError("Missing series folder")).split("/")[0];
            long archiveChapters = zip.stream()
                .filter(entry -> !entry.isDirectory() && entry.getName().endsWith(".cbz"))
                .count();
            if (archiveChapters < 2) throw new AssertionError("The collection fixture must contain multiple chapters");
            List<String> callbacks = new ArrayList<>();
            List<ZipEntry> chapters = ArchivePages.chapterEntries(zip);
            expect(archiveChapters, (long) chapters.size());
            expect(0, ArchivePages.importCollection(chapters, "Bundle", (entry, filename, series) -> {
                expect(expectedSeries, series);
                callbacks.add(filename);
                try (ZipInputStream stream = new ZipInputStream(zip.getInputStream(entry))) {
                    ZipEntry page = stream.getNextEntry();
                    if (page == null || page.isDirectory() || stream.read() == -1)
                        throw new AssertionError("No readable entry in " + filename);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                return 0;
            }));
            expect(archiveChapters, (long) callbacks.size());
            List<String> sorted = new ArrayList<>(callbacks);
            sorted.sort(ArchivePages::natural);
            expect(sorted, callbacks);
            System.out.printf("     %d chapters in one series%n", callbacks.size());
        }
    }
}
