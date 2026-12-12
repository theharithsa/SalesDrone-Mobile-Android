package com.salesdrone.app;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import com.salesdrone.app.data.*;

import java.io.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Files are opened through a single grant from the system document picker. */
final class WorkspaceDocuments {
    static final int OPEN = 3201, CREATE = 3202;
    static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final Activity activity;
    private final Consumer<String> error;
    private Consumer<WorkspaceToolActivity.Document> reader;
    private byte[] output;
    private Runnable saved;

    WorkspaceDocuments(Activity activity, Consumer<String> error) {
        this.activity = activity;
        this.error = error;
    }

    void open(String[] types, Consumer<WorkspaceToolActivity.Document> receive) {
        reader = receive;
        launch(
                new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .setType("*/*")
                        .putExtra(Intent.EXTRA_MIME_TYPES, types),
                OPEN);
    }

    void create(String name, String type, byte[] bytes, Runnable done) {
        output = bytes;
        saved = done;
        launch(
                new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .setType(type)
                        .putExtra(Intent.EXTRA_TITLE, name),
                CREATE);
    }

    private void launch(Intent i, int code) {
        try {
            activity.startActivityForResult(i.addCategory(Intent.CATEGORY_OPENABLE), code);
        } catch (ActivityNotFoundException e) {
            clear();
            error.accept("The system file picker is unavailable.");
        }
    }

    void returned(int code, int status, Intent data) {
        Consumer<WorkspaceToolActivity.Document> receive = reader;
        Runnable done = saved;
        byte[] bytes = output;
        clear();
        if (status != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            error.accept("Choose a file from the document picker.");
            return;
        }
        ContentResolver resolver = activity.getContentResolver();
        IO.execute(
                () -> {
                    try {
                        if (code == OPEN && receive != null) {
                            String name = "Document";
                            try (Cursor c =
                                    resolver.query(
                                            uri,
                                            new String[] {OpenableColumns.DISPLAY_NAME},
                                            null,
                                            null,
                                            null)) {
                                if (c != null && c.moveToFirst()) name = c.getString(0);
                            }
                            try (InputStream in = resolver.openInputStream(uri)) {
                                if (in == null)
                                    throw new IOException("The file could not be opened.");
                                ByteArrayOutputStream out = new ByteArrayOutputStream();
                                byte[] buf = new byte[8192];
                                int n;
                                while ((n = in.read(buf)) != -1) {
                                    if (out.size() + n > 10 * 1024 * 1024)
                                        throw new IOException("Choose a file smaller than 10 MB.");
                                    out.write(buf, 0, n);
                                }
                                var file =
                                        new WorkspaceToolActivity.Document(
                                                name, resolver.getType(uri), out.toByteArray());
                                activity.runOnUiThread(() -> receive.accept(file));
                            }
                        } else if (code == CREATE && bytes != null) {
                            try (OutputStream out = resolver.openOutputStream(uri, "wt")) {
                                if (out == null)
                                    throw new IOException("The destination could not be opened.");
                                out.write(bytes);
                            }
                            activity.runOnUiThread(done);
                        }
                    } catch (Exception e) {
                        activity.runOnUiThread(
                                () ->
                                        error.accept(
                                                e.getMessage() == null
                                                        ? "The document could not be transferred."
                                                        : e.getMessage()));
                    }
                });
    }

    void clear() {
        reader = null;
        output = null;
        saved = null;
    }
}
