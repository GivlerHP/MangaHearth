package com.local.mangareader;

import android.content.ContentResolver;
import android.content.SharedPreferences;
import android.net.Uri;
import org.json.JSONObject;
import java.io.*;
import java.util.*;

final class ProgressBackup {
    static void transfer(ContentResolver resolver, SharedPreferences prefs, Uri uri, boolean export)
            throws Exception {
        if (export) {
            JSONObject backup = new JSONObject();
            backup.put("version", 1);
            JSONObject progress = new JSONObject();
            for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
                if (progressKey(entry.getKey())) progress.put(entry.getKey(), entry.getValue());
            }
            backup.put("progress", progress);
            try (OutputStream stream = resolver.openOutputStream(uri, "wt")) {
                if (stream == null) throw new IOException();
                stream.write(backup.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } else {
            JSONObject backup;
            try (InputStream stream = resolver.openInputStream(uri);
                 ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
                if (stream == null) throw new IOException();
                byte[] bytes = new byte[4096];
                int count;
                while ((count = stream.read(bytes)) != -1) {
                    if (buffer.size() + count > 4 * 1024 * 1024) throw new IOException();
                    buffer.write(bytes, 0, count);
                }
                backup = new JSONObject(buffer.toString("UTF-8"));
            }
            if (backup.getInt("version") != 1) throw new IOException();
            JSONObject progress = backup.getJSONObject("progress");
            SharedPreferences.Editor edit = prefs.edit();
            for (Iterator<String> it = progress.keys(); it.hasNext();) {
                String key = it.next();
                if (!progressKey(key)) continue;
                Object value = progress.get(key);
                if (key.startsWith("pin:")) {
                    if (Pin.parse(key, value) != null) edit.putString(key, (String)value);
                } else if (key.startsWith("bookmark:")) {
                    if (Bookmark.parse(key, value) != null) edit.putString(key, (String) value);
                } else if (key.startsWith("status:")) {
                    if (value instanceof String && LibraryCategory.savedStatus((String)value) != null)
                        edit.putString(key, (String)value);
                } else if (key.equals("resume") && value instanceof String && ((String)value).matches("[a-f0-9]{64}\\.cbz"))
                    edit.putString(key, (String)value);
                else if (key.startsWith("favorite:") || key.startsWith("history:") || key.startsWith("read:") || key.startsWith("mode:") || key.startsWith("rtl:")) {
                    if (value instanceof Boolean) edit.putBoolean(key, (Boolean)value);
                } else if (key.startsWith("time:") && value instanceof Number) {
                    edit.putLong(key, Math.max(0L, ((Number)value).longValue()));
                } else if (!key.equals("resume") && value instanceof Number) {
                    edit.putInt(key, (int)Math.max(0L, Math.min(Integer.MAX_VALUE, ((Number)value).longValue())));
                }
            }
            if (!edit.commit()) throw new IOException();
        }
    }

    static boolean progressKey(String key) {
        return Pin.validKey(key) || Bookmark.validKey(key) || key.startsWith("favorite:") || key.startsWith("history:") || key.startsWith("status:")
            || key.equals("resume") || key.startsWith("mode:") || key.startsWith("rtl:")
            || key.matches("(page|offset|count|read|time):[a-f0-9]{64}\\.cbz");
    }
}
