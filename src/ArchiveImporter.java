package com.local.mangareader;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.zip.*;
import static com.local.mangareader.ArchivePages.*;

final class ArchiveImporter {
    private final Context context;
    private final SharedPreferences prefs;
    private final Consumer<String> status;
    final ArrayList<String> importErrors = new ArrayList<>();

    ArchiveImporter(Context context, SharedPreferences prefs, Consumer<String> status) {
        this.context = context;
        this.prefs = prefs;
        this.status = status;
    }

    int importTree(Uri tree, String id, String folder, ArrayList<Chapter> added) throws IOException {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
        int errors = 0;
        try (Cursor cursor = context.getContentResolver().query(children, new String[] {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, OpenableColumns.DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
            if (cursor == null) throw new IOException("Folder unavailable");
            while (cursor.moveToNext()) {
                String child = cursor.getString(0), name = cursor.getString(1), mime = cursor.getString(2);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    errors += importTree(tree, child, name, added);
                } else if (isArchive(name)) {
                    errors += addFile(DocumentsContract.buildDocumentUriUsingTree(tree, child), name, folder, added);
                }
            }
        }
        return errors;
    }

    boolean isArchive(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".cbz") || lower.endsWith(".zip");
    }

    String display(Uri uri) {
        try (Cursor cursor = context.getContentResolver().query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) return cursor.getString(0);
        }
        return "Манга";
    }

    int addFile(Uri uri, String name, String folder, ArrayList<Chapter> added) {
        if (uri == null) return importError(name, "файл недоступен");
        try {
            if (name == null) name = display(uri);
            if (!isArchive(name)) return importError(name, "формат файла");
            try (InputStream input = context.getContentResolver().openInputStream(uri)) {
                if (input == null) return importError(name, "файл недоступен");
                return importArchive(input, name, folder, added, true);
            }
        } catch (Exception e) {
            return importError(name, "ошибка доступа или записи");
        }
    }

    int importArchive(InputStream input, String name, String folder, ArrayList<Chapter> added,
                      boolean allowCollection) {
        File temp = null;
        try {
            status.accept(name);
            String title = name.substring(0, name.length() - 4);
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            temp = File.createTempFile("manga-", ".part", context.getFilesDir());
            try (OutputStream output = new FileOutputStream(temp)) {
                byte[] buffer = new byte[65536];
                int size;
                while ((size = input.read(buffer)) != -1) {
                    digest.update(buffer, 0, size);
                    output.write(buffer, 0, size);
                }
            }
            try (ZipFile zip = new ZipFile(temp)) {
                List<ZipEntry> chapters = allowCollection ? chapterEntries(zip) : Collections.emptyList();
                if (!chapters.isEmpty()) {
                    return importMembers(zip, chapters, title, added);
                }
                List<String> entries = names(zip);
                if (entries.isEmpty() || bounds(zip, entries.get(0)).outWidth <= 0)
                    return importError(name, "нет читаемых изображений");
            }

            StringBuilder hex = new StringBuilder();
            for (byte value : digest.digest()) hex.append(String.format(Locale.ROOT, "%02x", value & 255));
            String file = hex + ".cbz";
            File dest = new File(context.getFilesDir(), file);
            if (dest.exists()) return 0;

            Matcher matcher = CHAPTER.matcher(title);
            if (!matcher.matches()) matcher = NUMBER.matcher(title);
            String prefix = matcher.matches() ? matcher.group(1).trim() : "";
            String series = folder != null ? folder : !prefix.isEmpty() ? prefix :
                matcher.matches() ? "Импортированные главы" : title;
            if (!temp.renameTo(dest)) return importError(name, "не удалось сохранить копию");
            prefs.edit().putString("title:" + file, title).putString("series:" + file, series)
                .putBoolean("archiveChecked:" + file, true).commit();
            added.add(new Chapter(file, title, series));
            return 0;
        } catch (Exception e) {
            return importError(name, e instanceof ZipException ? "повреждён архив" : "ошибка доступа или записи");
        } finally {
            if (temp != null && temp.exists()) temp.delete();
        }
    }

    int importMembers(ZipFile zip, List<ZipEntry> members, String title, ArrayList<Chapter> added) {
        return importCollection(members, title, (chapter, filename, series) -> {
            try (InputStream member = zip.getInputStream(chapter)) {
                return importArchive(member, filename, series, added, false);
            } catch (IOException e) {
                return importError(filename, "не удалось прочитать вложенную главу");
            }
        });
    }

    int importError(String name, String reason) {
        if (importErrors.size() < 30) importErrors.add((name == null ? "Файл" : name) + " · " + reason);
        return 1;
    }
}
