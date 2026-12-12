package com.salesdrone.app;

import android.util.Base64;

import com.salesdrone.app.data.*;

import org.json.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One bounded transfer per lead view. The host supplies both the lead ID and authenticated client.
 */
final class LeadFilesTransfer {
    private static final int MAX = 8 * 1024 * 1024, CHUNK = 48 * 1024;
    private final String lead;
    private final SalesDroneApi api;
    private final Pattern content;
    private String handle = "", attachment;
    private int expected;
    private byte[] downloaded;
    private ByteArrayOutputStream upload;

    LeadFilesTransfer(String lead, SalesDroneApi api) {
        this.lead = lead;
        this.api = api;
        content =
                Pattern.compile(
                        "/leads/"
                                + Pattern.quote(lead)
                                + "/attachments/([A-Za-z0-9_:-]+)"
                                + "/content");
    }

    void clear() {
        handle = "";
        downloaded = null;
        upload = null;
        attachment = null;
    }

    void run(String action, JSONObject msg, Result<JSONObject> result) throws JSONException {
        if ("attachmentUpload".equals(action) || "attachmentDownload".equals(action)) {
            Matcher m = content.matcher(msg.optString("path"));
            if (!m.matches() || api == null) {
                invalid(result);
                return;
            }
            clear();
            String token = UUID.randomUUID().toString();
            handle = token;
            attachment = m.group(1);
            if ("attachmentDownload".equals(action)) {
                api.fileContent(
                        lead,
                        attachment,
                        null,
                        new Result<>() {
                            public void success(byte[] bytes) {
                                if (!token.equals(handle)) {
                                    invalid(result);
                                    return;
                                }
                                downloaded = bytes;
                                try {
                                    result.success(
                                            new JSONObject()
                                                    .put("handle", token)
                                                    .put("size", bytes.length));
                                } catch (JSONException e) {
                                    invalid(result);
                                }
                            }

                            public void failure(ApiError e) {
                                result.failure(e);
                            }
                        });
            } else {
                expected = msg.optInt("size");
                if (expected <= 0 || expected > MAX) {
                    clear();
                    invalid(result);
                    return;
                }
                upload = new ByteArrayOutputStream(expected);
                result.success(new JSONObject().put("handle", handle));
            }
            return;
        }
        if (handle.isEmpty() || !handle.equals(msg.optString("handle"))) {
            invalid(result);
            return;
        }
        switch (action) {
            case "attachmentAppend" -> {
                String chunk = msg.optString("chunk");
                if (upload == null || chunk.length() > 65536) {
                    invalid(result);
                    return;
                }
                byte[] bytes;
                try {
                    bytes = Base64.decode(chunk, Base64.NO_WRAP);
                } catch (IllegalArgumentException e) {
                    invalid(result);
                    return;
                }
                if (upload.size() + bytes.length > expected) {
                    invalid(result);
                    return;
                }
                upload.write(bytes, 0, bytes.length);
                result.success(new JSONObject());
            }
            case "attachmentCommit" -> {
                if (upload == null || upload.size() != expected) {
                    invalid(result);
                    return;
                }
                byte[] bytes = upload.toByteArray();
                upload = null;
                api.fileContent(
                        lead,
                        attachment,
                        bytes,
                        new Result<>() {
                            public void success(byte[] response) {
                                try {
                                    result.success(
                                            new JSONObject(
                                                    new String(response, StandardCharsets.UTF_8)));
                                } catch (JSONException e) {
                                    invalid(result);
                                }
                            }

                            public void failure(ApiError e) {
                                result.failure(e);
                            }
                        });
            }
            case "attachmentRead" -> {
                int off = msg.optInt("offset", -1);
                if (downloaded == null || off < 0 || off >= downloaded.length) {
                    invalid(result);
                    return;
                }
                result.success(
                        new JSONObject()
                                .put(
                                        "chunk",
                                        Base64.encodeToString(
                                                downloaded,
                                                off,
                                                Math.min(CHUNK, downloaded.length - off),
                                                Base64.NO_WRAP)));
            }
            case "attachmentRelease" -> {
                clear();
                result.success(new JSONObject());
            }
            default -> invalid(result);
        }
    }

    private static void invalid(Result<JSONObject> result) {
        result.failure(new ApiError(400, "FILE", "Select the file again and retry the transfer."));
    }
}
