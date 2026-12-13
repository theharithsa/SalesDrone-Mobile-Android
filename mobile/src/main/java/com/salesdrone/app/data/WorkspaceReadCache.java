package com.salesdrone.app.data;

import android.net.Uri;
import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.LongSupplier;

/** One verified login. No disk, tokens, searches, attachments, cursors or individual records. */
final class WorkspaceReadCache {
    private static final int MAX_ENTRIES = 24;
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private final LongSupplier clock;
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(16, .75f, true);
    private final Map<String, FutureTask<byte[]>> pending = new HashMap<>();
    private int bytes;
    private long generation;
    private String scope, revision;

    private record Entry(byte[] data, long expires) {}
    interface Loader { byte[] load() throws ApiError; }

    WorkspaceReadCache() { this(SystemClock::elapsedRealtime); }
    WorkspaceReadCache(LongSupplier clock) { this.clock = clock; }

    static long lifetime(Uri uri) {
        String query = uri.getEncodedQuery();
        return switch (uri.getPath()) {
            case "/api/v1/dashboard" -> query == null ? 30_000 : 0;
            case "/api/v1/field-options" -> query == null ? 45_000 : 0;
            case "/api/v1/companies" -> query == null ? 15_000 : 0;
            case "/api/v1/tasks" -> "view=accessible".equals(query) ? 15_000 : 0;
            case "/api/v1/leads" -> query == null || "field=name".equals(query) || "field=all".equals(query) ? 15_000 : 0;
            default -> 0;
        };
    }

    static String access(JSONObject profile) {
        JSONObject member = profile.optJSONObject("member");
        JSONObject identity = profile.optJSONObject("identity");
        if (member == null || identity == null || !member.optBoolean("active")
                || identity.optString("uid").isEmpty()) return null;
        return new org.json.JSONArray().put(identity.optString("uid"))
                .put(member.opt("role")).put(member.opt("scope")).put(member.opt("version"))
                .put(member.opt("accessPolicyVersion")).put(member.opt("capabilities"))
                .put(member.opt("leadFeatureAccess")).put(profile.optBoolean("emailBeta")).toString();
    }

    synchronized void verified(JSONObject profile) {
        String next = access(profile);
        String token = profile.optString("workspaceRevision", "");
        if (next == null || !next.equals(scope) || !token.equals(revision)) invalidate();
        scope = next;
        revision = token;
    }

    synchronized long generation() { return generation; }
    synchronized boolean enabled() { return scope != null; }
    synchronized boolean matches(JSONObject profile) {
        return scope != null && scope.equals(access(profile));
    }

    synchronized void revoke() {
        scope = revision = null;
        invalidate();
    }

    synchronized void invalidate() {
        generation++;
        entries.clear();
        pending.clear();
        bytes = 0;
    }

    // Called only by network workers. Never hold the monitor for I/O or JSON decoding.
    JSONObject read(Uri uri, long ttl, long stamp, Loader loader) throws ApiError {
        String key = uri.toString();
        FutureTask<byte[]> task = null;
        byte[] hit = null;
        boolean owner = false;
        synchronized (this) {
            if (stamp != generation || scope == null) throw changed();
            Entry entry = entries.get(key);
            if (entry != null && entry.expires > clock.getAsLong()) hit = entry.data;
            else {
                if (entry != null) remove(key);
                task = pending.get(key);
                if (task == null) {
                    owner = true;
                    task = new FutureTask<>(loader::load);
                    pending.put(key, task);
                }
            }
        }
        if (hit != null) return decode(hit);
        try {
            if (owner) task.run();
            byte[] data = task.get();
            JSONObject decoded = decode(data);
            synchronized (this) {
                if (stamp != generation) throw changed();
                if (owner && data.length <= MAX_BYTES) {
                    while (bytes + data.length > MAX_BYTES || entries.size() >= MAX_ENTRIES)
                        remove(entries.keySet().iterator().next());
                    entries.put(key, new Entry(data, clock.getAsLong() + ttl));
                    bytes += data.length;
                }
            }
            return decoded;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw changed();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof ApiError failure) throw failure;
            throw new ApiError(0, "NETWORK_ERROR", "Could not load this workspace. Please retry.");
        } finally {
            if (owner) synchronized (this) { pending.remove(key, task); }
        }
    }

    private void remove(String key) { bytes -= entries.remove(key).data.length; }

    static ApiError changed() {
        return new ApiError(0, "WORKSPACE_CHANGED", "Workspace updated. Refresh to see the latest data.");
    }

    private static JSONObject decode(byte[] bytes) throws ApiError {
        try { return new JSONObject(new String(bytes, StandardCharsets.UTF_8)); }
        catch (JSONException malformed) {
            throw new ApiError(200, "INVALID_RESPONSE", "SalesDrone returned an unreadable response.");
        }
    }
}
