package com.local.mangareader;

import android.graphics.Bitmap;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Rect;
import android.graphics.BitmapFactory;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

final class ArchivePages {
    static final Pattern CHAPTER = Pattern.compile(
        "(?i)^(.*?)[ _.-]*(?:vol(?:ume)?|том)\\s*\\d+(?:[.,]\\d+)?[ _.-]+(?:ch(?:apter)?|глава)\\s*(\\d+(?:[.,]\\d+)?).*$");
    static final Pattern NUMBER = Pattern.compile("(?i)^(.*?)[ _.-]*(?:ch(?:apter)?|глава)[ _.-]*(\\d+(?:[.,]\\d+)?).*$");
    static final Pattern TOKENS = Pattern.compile("\\d+|\\D+");
    static String chapterTitle(String title) {
        Matcher matcher = CHAPTER.matcher(title);
        if (!matcher.matches()) matcher = NUMBER.matcher(title);
        if (!matcher.matches()) return title;
        String number = matcher.group(2).replace(',', '.').replaceFirst("^0+(?=[0-9])", "");
        if (number.contains(".")) number = number.replaceFirst("0+$", "").replaceFirst("[.]$", "");
        return "Глава " + number;
    }
    interface ChapterImport {
        int accept(ZipEntry entry, String filename, String series);
    }

    static int importCollection(List<ZipEntry> chapters, String title, ChapterImport importer) {
        int errors = 0;
        for (ZipEntry chapter : chapters) {
            String path = chapter.getName().replace((char) 92, '/');
            String filename = path.substring(path.lastIndexOf('/') + 1);
            errors += importer.accept(chapter, filename, archiveCollection(path, title));
        }
        return errors;
    }

    static List<ZipEntry> chapterEntries(ZipFile zip) {
        ArrayList<ZipEntry> chapters = new ArrayList<>();
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName().replace((char) 92, '/').toLowerCase(Locale.ROOT);
            if (!entry.isDirectory() && !name.startsWith("__macosx/") &&
                (name.endsWith(".cbz") || name.endsWith(".zip"))) chapters.add(entry);
        }
        chapters.sort((a, b) -> natural(a.getName(), b.getName()));
        return chapters;
    }

    static String archiveCollection(String path, String fallback) {
        int slash = path.indexOf('/');
        if (slash <= 0) return fallback;
        String directory = path.substring(0, slash).trim();
        return directory.isEmpty() || directory.equals(".") || directory.equals("..") ? fallback : directory;
    }
    static int natural(String a, String b) {
        Matcher left = TOKENS.matcher(a.toLowerCase(Locale.ROOT)), right = TOKENS.matcher(b.toLowerCase(Locale.ROOT));
        while (left.find() && right.find()) {
            String x = left.group(), y = right.group();
            int compare;
            if (Character.isDigit(x.charAt(0)) && Character.isDigit(y.charAt(0))) {
                x = x.replaceFirst("^0+(?!$)", "");
                y = y.replaceFirst("^0+(?!$)", "");
                compare = Integer.compare(x.length(), y.length());
                if (compare == 0) compare = x.compareTo(y);
            } else compare = x.compareTo(y);
            if (compare != 0) return compare;
        }
        return a.compareToIgnoreCase(b);
    }
    static List<String> names(ZipFile zip) {
        ArrayList<String> result = new ArrayList<>();
        Enumeration<? extends ZipEntry> all = zip.entries();
        while (all.hasMoreElements()) {
            ZipEntry entry = all.nextElement();
            String name = entry.getName(), lower = name.toLowerCase(Locale.ROOT);
            if (!entry.isDirectory() && !lower.startsWith("__macosx/") &&
                lower.matches(".*\\.(jpe?g|png|webp|gif|bmp|avif)$")) result.add(name);
        }
        result.sort(ArchivePages::natural);
        return result;
    }

    static BitmapFactory.Options bounds(ZipFile zip, String name) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream stream = zip.getInputStream(zip.getEntry(name))) {
            BitmapFactory.decodeStream(stream, null, options);
        }
        return options;
    }

    static Bitmap decode(ZipFile zip, String name, int width) throws IOException {
        return decode(zip, name, width, 1_000_000L);
    }

    static Bitmap decodePage(ZipFile zip, Page page, int width) throws IOException {
        if (page.height == page.sourceHeight) return decode(zip, page.name, width, 3_000_000L);
        try (InputStream stream = zip.getInputStream(zip.getEntry(page.name))) {
            BitmapRegionDecoder decoder = BitmapRegionDecoder.newInstance(stream, false);
            if (decoder == null) throw new IOException("Unsupported image region");
            try {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 1;
                while ((long) page.width * page.height / options.inSampleSize / options.inSampleSize > 3_000_000L)
                    options.inSampleSize *= 2;
                Rect region = new Rect(0, page.top, page.width, page.top + page.height);
                return decoder.decodeRegion(region, options);
            } finally {
                decoder.recycle();
            }
        }
    }

    static Bitmap decode(ZipFile zip, String name, int width, long maximumPixels) throws IOException {
        BitmapFactory.Options config = bounds(zip, name);
        int scale = 1;
        while (config.outWidth / (scale * 2) >= width ||
                (long) config.outWidth * config.outHeight / ((long) scale * scale) > maximumPixels) scale *= 2;
        config.inJustDecodeBounds = false;
        config.inSampleSize = scale;
        try (InputStream stream = zip.getInputStream(zip.getEntry(name))) {
            return BitmapFactory.decodeStream(stream, null, config);
        }
    }
}
