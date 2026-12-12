package com.salesdrone.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.util.Base64;
import android.webkit.ValueCallback;

import com.salesdrone.app.data.ApiError;
import com.salesdrone.app.data.Result;

import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Only files explicitly selected in the Android document picker enter or leave a workspace screen.
 */
final class WorkspaceDocuments {
    static final int PICK = 3201, SAVE = 3202;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final Activity activity;
    private ValueCallback<Uri[]> selected;
    private String handle;
    private OutputStream stream;
    private Result<JSONObject> completion;

    WorkspaceDocuments(Activity activity) {
        this.activity = activity;
    }

    boolean pick(ValueCallback<Uri[]> callback, boolean attachment) {
        if (selected != null) selected.onReceiveValue(null);
        selected = callback;
        Intent intent =
                new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*")
                        .putExtra(
                                Intent.EXTRA_MIME_TYPES,
                                attachment
                                        ? new String[] {
                                            "image/*",
                                            "text/plain",
                                            "text/csv",
                                            "application/pdf",
                                            "application/msword",
                                            "application/vnd.ms-excel",
                                            "application/vnd.ms-powerpoint",
                                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                            "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                                        }
                                        : new String[] {
                                            "text/csv",
                                            "text/comma-separated-values",
                                            "text/plain",
                                            "application/csv",
                                            "application/vnd.ms-excel",
                                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                                        });
        try {
            activity.startActivityForResult(intent, PICK);
        } catch (ActivityNotFoundException e) {
            selected.onReceiveValue(null);
            selected = null;
        }
        return true;
    }

    void start(String name, boolean attachment, Result<JSONObject> result) {
        boolean xlsx = name.matches("SalesDrone-(demo-)?leads-[0-9]{4}-[0-9]{2}-[0-9]{2}\\.xlsx");
        boolean safeName =
                name.length() > 0
                        && name.length() <= 160
                        && !name.startsWith(".")
                        && !name.matches(".*[\\p{Cntrl}/\\\\].*")
                        && name.toLowerCase(java.util.Locale.ROOT)
                                .matches(
                                        ".+\\.(jpg|jpeg|png|gif|webp|pdf|txt|csv|docx?|xlsx?|pptx?)");
        if (completion != null
                || handle != null
                || !safeName && attachment
                || !attachment
                        && !xlsx
                        && !name.matches(
                                "SalesDrone-(enquiry-template\\.csv|import-(errors|results)\\.json)")) {
            result.failure(new ApiError(400, "FILE", "This file cannot be saved here."));
            return;
        }
        completion = result;
        String mime =
                xlsx
                        ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                        : name.endsWith(".csv") ? "text/csv" : "application/json";
        if (attachment) {
            String type =
                    android.webkit.MimeTypeMap.getSingleton()
                            .getMimeTypeFromExtension(
                                    name.substring(name.lastIndexOf('.') + 1)
                                            .toLowerCase(java.util.Locale.ROOT));
            mime = type != null ? type : "application/octet-stream";
        }
        try {
            activity.startActivityForResult(
                    new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType(mime)
                            .putExtra(Intent.EXTRA_TITLE, name),
                    SAVE);
        } catch (ActivityNotFoundException e) {
            cancel();
        }
    }

    void chunk(String id, String encoded, boolean end, Result<JSONObject> result) {
        if (handle == null || !handle.equals(id) || encoded.length() > 65536) {
            result.failure(new ApiError(400, "FILE", "This export has expired."));
            return;
        }
        OutputStream out = stream;
        if (end) {
            handle = null;
            stream = null;
        }
        IO.execute(
                () -> {
                    try {
                        if (end) out.close();
                        else out.write(Base64.decode(encoded, Base64.DEFAULT));
                        activity.runOnUiThread(() -> result.success(new JSONObject()));
                    } catch (IOException | IllegalArgumentException e) {
                        activity.runOnUiThread(
                                () ->
                                        result.failure(
                                                new ApiError(
                                                        0,
                                                        "FILE",
                                                        "The document could not be written.")));
                    }
                });
    }

    void returned(int request, int status, Intent data) {
        Uri uri = status == Activity.RESULT_OK && data != null ? data.getData() : null;
        if (uri != null && !"content".equals(uri.getScheme())) uri = null;
        if (request == PICK && selected != null) {
            selected.onReceiveValue(uri == null ? null : new Uri[] {uri});
            selected = null;
        } else if (request == SAVE && completion != null) {
            Result<JSONObject> done = completion;
            completion = null;
            if (uri == null) {
                done.success(new JSONObject());
                return;
            }
            Uri target = uri;
            IO.execute(
                    () -> {
                        try {
                            OutputStream opened =
                                    activity.getContentResolver().openOutputStream(target, "wt");
                            if (opened == null) throw new IOException();
                            activity.runOnUiThread(
                                    () -> {
                                        if (activity.isFinishing() || activity.isDestroyed()) {
                                            IO.execute(() -> close(opened));
                                            return;
                                        }
                                        stream = opened;
                                        handle = UUID.randomUUID().toString();
                                        done.success(
                                                new JSONObject(
                                                        java.util.Collections.singletonMap(
                                                                "handle", handle)));
                                    });
                        } catch (IOException | SecurityException e) {
                            activity.runOnUiThread(
                                    () ->
                                            done.failure(
                                                    new ApiError(
                                                            0,
                                                            "FILE",
                                                            "The document could not be opened.")));
                        }
                    });
        }
    }

    private static void close(OutputStream out) {
        try {
            out.close();
        } catch (IOException ignored) {
        }
    }

    void cancel() {
        if (selected != null) selected.onReceiveValue(null);
        selected = null;
        if (completion != null)
            completion.failure(new ApiError(0, "FILE", "The document picker closed."));
        completion = null;
        OutputStream opened = stream;
        stream = null;
        handle = null;
        if (opened != null) IO.execute(() -> close(opened));
    }
}
