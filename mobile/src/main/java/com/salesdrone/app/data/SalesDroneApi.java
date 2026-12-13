package com.salesdrone.app.data;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.salesdrone.app.telemetry.Telemetry;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** API client bound to one authenticated account and one sign-in generation. */
public final class SalesDroneApi implements WorkspaceApi {
    interface Authorization {
        boolean current();
        String[] tokens(boolean refresh) throws ApiError;
    }

    private static final ExecutorService NETWORK = Executors.newFixedThreadPool(4);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    interface Connections {
        HttpURLConnection open(URL url) throws IOException;
    }

    private final Uri base;
    private final Connections connections;
    private final Authorization auth;
    interface LocalTransport {
        byte[] request(String method, Uri uri, byte[] bytes, String contentType, String key) throws ApiError;
    }
    private final LocalTransport local;
    private final java.util.function.BooleanSupplier current;
    private final WorkspaceReadCache cache = new WorkspaceReadCache();

    boolean isCurrent() { return current.getAsBoolean(); }
    void verified(JSONObject profile) { cache.verified(profile); }
    void revoke() { cache.revoke(); }
    @Override public long dataVersion() { return local == null ? cache.generation() : -1; }
    @Override public void invalidateReads() { cache.invalidate(); }
    @Override public boolean sameAccess(JSONObject profile) {
        return local != null || (isCurrent() && cache.matches(profile));
    }

    SalesDroneApi(java.util.function.BooleanSupplier current, LocalTransport local) {
        this.base = Uri.parse("review://local");
        this.current = current;
        this.local = local;
        this.auth = null;
        this.connections = null;
    }

    SalesDroneApi(String projectId, Authorization auth) {
        this(projectId, auth, url -> (HttpURLConnection) url.openConnection());
    }

    SalesDroneApi(String projectId, Authorization auth, Connections connections) {
        this.connections = connections;
        if (!projectId.matches("[a-z][a-z0-9-]{4,28}[a-z0-9]")) throw new IllegalArgumentException("Invalid Firebase project.");
        this.base = Uri.parse("https://" + projectId + ".firebaseapp.com/api/v1");
        this.auth = auth;
        this.current = auth::current;
        this.local = null;
    }

    private Uri.Builder path(String... segments) {
        Uri.Builder builder = base.buildUpon();
        for (String part : segments) {
            if (part == null || part.isEmpty() || part.equals(".") || part.equals("..")
                    || part.contains("/") || part.contains("\\")) return null;
            builder.appendPath(part);
        }
        return builder;
    }

    private static void query(Uri.Builder path, String name, String value) {
        if (path != null && value != null && !value.isEmpty()) path.appendQueryParameter(name, value);
    }

    void profile(Result<JSONObject> result) {
        Uri.Builder route = path("me");
        if (local == null) query(route, "includeCacheRevision", "1");
        request("GET", route, null, null, result);
    }

    @Override public void dashboard(Result<JSONObject> result) {
        request("GET", path("dashboard"), null, null, result);
    }

    @Override public void dashboardInsights(Result<JSONObject> result) {
        request("POST", path("dashboard", "insights"), new JSONObject(), null, result);
    }

    private Uri.Builder settingsRoute(SettingsResource resource) {
        return switch (resource) {
            case PREFERENCES -> path("me");
            case EMAIL -> path("email", "preferences");
            case POLICY -> path("workspace-settings");
        };
    }

    @Override public void readSettings(SettingsResource resource, Result<JSONObject> result) {
        if (resource == SettingsResource.PREFERENCES) {
            profile(new Result<JSONObject>() {
                public void success(JSONObject response) { result.success(response.optJSONObject("preferences")); }
                public void failure(ApiError error) { result.failure(error); }
            });
            return;
        }
        request("GET", settingsRoute(resource), null, null, result);
    }

    @Override public void updateSettings(SettingsResource resource, JSONObject body, Result<JSONObject> result) {
        request("PATCH", settingsRoute(resource), body, null, result);
    }

    void acceptInvitation(String id, Result<JSONObject> result) {
        request("POST", path("invitations", id, "accept"), new JSONObject(), null, result);
    }

    @Override public void emailThreads(String folder, String cursor, Result<JSONObject> result) {
        Uri.Builder route = path("email", "threads");
        query(route, "filter", folder);
        query(route, "cursor", cursor);
        request("GET", route, null, null, result);
    }

    @Override public void leads(String field, String search, String cursor, Result<JSONObject> result) {
        leadsByStage(field, search, "", cursor, result);
    }

    @Override public void leadsByStage(String field, String search, String stage, String cursor, Result<JSONObject> result) {
        Uri.Builder route = path("leads");
        query(route, "stage", stage);
        query(route, "field", field);
        query(route, "search", search);
        query(route, "cursor", cursor);
        request("GET", route, null, null, result);
    }

    @Override public void companies(String search, String cursor, Result<JSONObject> result) {
        Uri.Builder route = path("companies");
        query(route, "search", search);
        query(route, "cursor", cursor);
        request("GET", route, null, null, result);
    }

    @Override public void companyLeads(String name, String cursor, Result<JSONObject> result) {
        Uri.Builder route = path("leads");
        Map<String, String> filter = new LinkedHashMap<>();
        filter.put("field", "company");
        filter.put("op", "exact");
        filter.put("value", name);
        query(route, "filters", new JSONArray().put(new JSONObject(filter)).toString());
        query(route, "cursor", cursor);
        request("GET", route, null, null, result);
    }

    @Override public void lead(String id, Result<JSONObject> result) {
        request("GET", path("leads", id), null, null, result);
    }

    @Override public void activities(String id, String cursor, Result<JSONObject> result) {
        leadCollection(id, LeadCollection.ACTIVITY, cursor, result);
    }

    @Override public void leadScore(String id, Result<JSONObject> result) {
        request("GET", path("leads", id, "score"), null, null, result);
    }

    @Override public void leadCollection(String id, LeadCollection collection, String cursor, Result<JSONObject> result) {
        Uri.Builder route = path("leads", id, collection.path);
        query(route, "cursor", cursor);
        request("GET", route, null, null, result);
    }

    @Override public void notifications(String cursor, Result<JSONObject> result) {
        Uri.Builder route = path("notifications");
        query(route, "cursor", cursor);
        request("GET", route, null, null, result);
    }

    @Override public void setNotificationRead(String id, boolean read, Result<JSONObject> result) {
        JSONObject body = new JSONObject(java.util.Collections.singletonMap("read", read));
        request("PATCH", path("notifications", id), body, null, result);
    }

    @Override public void task(String id, Result<JSONObject> result) {
        request("GET", path("tasks", id), null, null, result);
    }

    @Override public void tasks(String cursor, Result<JSONObject> result) {
        Uri.Builder route = path("tasks");
        query(route, "view", "accessible");
        query(route, "cursor", cursor);
        request("GET", route, null, null, result);
    }

    @Override public void fieldOptions(Result<JSONObject> result) {
        request("GET", path("field-options"), null, null, result);
    }

    @Override public void createLead(JSONObject body, String key, Result<JSONObject> result) {
        request("POST", path("leads"), body, key, result);
    }

    @Override public void updateLead(String id, JSONObject body, String key, Result<JSONObject> result) {
        request("PATCH", path("leads", id), body, key, result);
    }

    @Override public void addActivity(String id, JSONObject body, String key, Result<JSONObject> result) {
        request("POST", path("leads", id, "activities"), body, key, result);
    }

    @Override public void createTask(JSONObject body, String key, Result<JSONObject> result) {
        request("POST", path("tasks"), body, key, result);
    }

    @Override public void deleteTask(String id, JSONObject body, String key, Result<JSONObject> result) {
        request("DELETE", path("tasks", id), body, key, result);
    }

    @Override public void updateTask(String id, JSONObject body, String key, Result<JSONObject> result) {
        request("PATCH", path("tasks", id), body, key, result);
    }

    @Override public void updateSharedTask(String leadId, String id, JSONObject body, String key, Result<JSONObject> result) {
        request("PATCH", path("leads", leadId, "tasks", id), body, key, result);
    }

    public void workspaceRequest(WorkspaceTool tool, String method, String relative, JSONObject body,
            String key, Result<JSONObject> result) {
        Uri uri = tool.route(method, relative);
        if (uri == null || (key != null && !key.matches("[A-Za-z0-9._:-]{1,128}"))) {
            MAIN.post(() -> result.failure(new ApiError(400, "INVALID_ROUTE", "This operation is unavailable here.")));
            return;
        }
        Uri.Builder route = path(uri.getPathSegments().toArray(new String[0]));
        if (route != null) route.encodedQuery(uri.getEncodedQuery());
        request(method, route, body, key, result);
    }

    private void request(String method, Uri.Builder route, JSONObject json, String key, Result<JSONObject> result) {
        if (local == null && route != null && method.equals("GET") && json == null && key == null && cache.enabled()) {
            Uri uri = route.build();
            long ttl = WorkspaceReadCache.lifetime(uri);
            if (ttl > 0) {
                cachedRead(uri, ttl, result, true);
                return;
            }
        }
        byte[] bytes = json == null ? null : json.toString().getBytes(StandardCharsets.UTF_8);
        exchange(method, route, bytes, "application/json; charset=utf-8", key,
                data -> new JSONObject(new String(data, StandardCharsets.UTF_8)), result);
    }

    private void cachedRead(Uri uri, long ttl, Result<JSONObject> result, boolean retry) {
        long stamp = cache.generation();
        NETWORK.execute(() -> {
            try {
                if (!isCurrent()) throw LiveSession.changed();
                JSONObject response = cache.read(uri, ttl, stamp, () ->
                        remote("GET", uri.toString(), null, "application/json; charset=utf-8", null, data -> data));
                MAIN.post(() -> {
                    if (!isCurrent()) result.failure(LiveSession.changed());
                    else if (stamp == cache.generation()) result.success(response);
                    else retryRead(uri, ttl, result, retry);
                });
            } catch (ApiError error) {
                MAIN.post(() -> {
                    if (!isCurrent()) result.failure(LiveSession.changed());
                    else if ("WORKSPACE_CHANGED".equals(error.code)) retryRead(uri, ttl, result, retry);
                    else {
                        invalidateOnError(error);
                        result.failure(error);
                    }
                });
            }
        });
    }

    private void retryRead(Uri uri, long ttl, Result<JSONObject> result, boolean retry) {
        if (retry && cache.enabled()) cachedRead(uri, ttl, result, false);
        else result.failure(WorkspaceReadCache.changed());
    }

    private void invalidateOnError(ApiError error) {
        if (error.status == 401 || error.status == 403) cache.revoke();
        else if (error.status == 404 || error.status == 409) cache.invalidate();
    }

    public void fileContent(String leadId, String attachmentId, byte[] upload, Result<byte[]> result) {
        exchange(upload == null ? "GET" : "PUT", path("leads", leadId, "attachments", attachmentId, "content"),
                upload, "application/octet-stream", null, data -> data, result);
    }

    private interface Decoder<T> { T read(byte[] bytes) throws JSONException; }

    private <T> void exchange(String method, Uri.Builder route, byte[] bytes, String contentType, String key,
            Decoder<T> decoder, Result<T> result) {
        if (route == null) {
            MAIN.post(() -> result.failure(new ApiError(400, "INVALID_ROUTE", "This record has an invalid identifier.")));
            return;
        }
        Uri uri = route.build();
        String name = uri.getPath();
        boolean write = local == null && !method.equals("GET")
                && !"/api/v1/dashboard/insights".equals(name)
                && !"/api/v1/devices".equals(name) && !name.startsWith("/api/v1/devices/")
                && !name.startsWith("/api/v1/notifications/");
        NETWORK.execute(() -> {
            try {
                T response;
                if (!current.getAsBoolean()) throw LiveSession.changed();
                if (local != null) {
                    try { response = decoder.read(local.request(method, uri, bytes, contentType, key)); }
                    catch (JSONException malformed) { throw new ApiError(0, "REVIEW_RESPONSE", "Could not read the local workspace response."); }
                } else {
                    response = remote(method, uri.toString(), bytes, contentType, key, decoder);
                }
                T value = response;
                MAIN.post(() -> {
                    if (write) cache.invalidate();
                    if (current.getAsBoolean()) result.success(value);
                    else result.failure(LiveSession.changed());
                });
            } catch (ApiError error) {
                MAIN.post(() -> {
                    // A timeout after sending a mutation may still mean the server committed it.
                    if (write) cache.invalidate();
                    invalidateOnError(error);
                    result.failure(current.getAsBoolean() ? error : LiveSession.changed());
                });
            }
        });
    }

    private <T> T remote(String method, String url, byte[] bytes, String contentType, String key,
            Decoder<T> decoder) throws ApiError {
        try {
            return send(method, url, bytes, contentType, key, tokensForRequest(false), decoder);
        } catch (ApiError err) {
            if (!(err.status == 401 && err.code.equals("UNAUTHENTICATED")) &&
                    !(err.status == 403 && err.code.equals("APP_CHECK"))) throw err;
            return send(method, url, bytes, contentType, key, tokensForRequest(true), decoder);
        }
    }

    private String[] tokensForRequest(boolean refresh) throws ApiError {
        if (!auth.current()) throw LiveSession.changed();
        return auth.tokens(refresh);
    }

    private <T> T send(String method, String url, byte[] bytes, String contentType, String key, String[] tokens, Decoder<T> decoder) throws ApiError {
        if (!auth.current()) throw LiveSession.changed();

        HttpURLConnection connection = null;
        Telemetry.Request trace = null;
        int status = 0;
        try {
            connection = connections.open(new URL(url));
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setUseCaches(false);
            connection.setRequestMethod(method);
            connection.setRequestProperty("Accept", contentType.equals("application/octet-stream") ? "*/*" : "application/json");
            connection.setRequestProperty("Cache-Control", "no-store");
            connection.setRequestProperty("Authorization", "Bearer " + tokens[0]);
            connection.setRequestProperty("X-Firebase-AppCheck", tokens[1]);
            if (key != null && !key.isEmpty()) connection.setRequestProperty("Idempotency-Key", key);
            if (!auth.current()) throw LiveSession.changed();
            trace = Telemetry.begin(connection);
            if (bytes != null) {
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(bytes.length);
                connection.setRequestProperty("Content-Type", contentType);
                try (OutputStream output = connection.getOutputStream()) { output.write(bytes); }
            }
            status = connection.getResponseCode();
            if (!auth.current()) throw LiveSession.changed();
            boolean ok = status >= 200 && status < 300;
            byte[] body = readLimited(ok ? connection.getInputStream() : connection.getErrorStream(), 8 * 1024 * 1024);
            if (!ok) throw serverFailure(status, new String(body, StandardCharsets.UTF_8));
            return decoder.read(body);
        } catch (IOException e) {
            throw new ApiError(0, "NETWORK_ERROR", "SalesDrone could not confirm the request. Check your connection and retry.");
        } catch (JSONException e) {
            throw new ApiError(status, "INVALID_RESPONSE", "SalesDrone returned an unreadable response.");
        } finally {
            if (trace != null) trace.finish(status);
            if (connection != null) connection.disconnect();
        }
    }

    static byte[] readLimited(InputStream stream, int maxBytes) throws IOException {
        if (stream == null) return new byte[0];
        try (InputStream input = stream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int length;
            while ((length = input.read(buffer)) != -1) {
                if (output.size() + length > maxBytes) throw new IOException("Response too large");
                output.write(buffer, 0, length);
            }
            return output.toByteArray();
        }
    }

    private static ApiError serverFailure(int status, String body) {
        try {
            JSONObject error = new JSONObject(body).getJSONObject("error");
            return new ApiError(status, error.getString("code"), error.getString("message"));
        } catch (JSONException e) {
            return new ApiError(status, "HTTP_ERROR", "The SalesDrone service could not complete this request.");
        }
    }
}
