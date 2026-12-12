package com.salesdrone.app.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;
import com.salesdrone.app.BuildConfig;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Per-install local CRM. It has no Firebase session or HTTP client. */
public final class ReviewSession {
    private final ReviewEngine engine;
    private final SharedPreferences mode;
    private final AtomicInteger generation = new AtomicInteger();
    private final Consumer<String> reminder;

    public ReviewSession(Context context, Consumer<String> reminder) {
        this.engine = new ReviewEngine(context.getApplicationContext());
        this.mode = context.getSharedPreferences("workspace-mode", Context.MODE_PRIVATE);
        this.reminder = reminder;
    }
    public boolean active() { return mode.getBoolean("review", false); }
    public void enter() {
        generation.incrementAndGet();
        mode.edit().remove("demo").putBoolean("review", true).apply();
    }
    public void leave() {
        generation.incrementAndGet();
        mode.edit().remove("review").apply();
    }
    public void invalidate() { generation.incrementAndGet(); }
    public void reset() { synchronized (engine) { engine.reset(); } }
    public SalesDroneApi api() {
        int owner = generation.get();
        return new SalesDroneApi(() -> active() && owner == generation.get(), (method, uri, body, type, key) -> {
            synchronized (engine) {
                if (!active() || owner != generation.get()) throw LiveSession.changed();
                return request(method, uri, body, type, key);
            }
        });
    }
    public void profile(Result<JSONObject> result) { api().profile(result); }
    private byte[] request(String method, Uri uri, byte[] body, String type, String key) throws ApiError {
        try {
            JSONObject reply = engine.exchange(method, uri, body, type, key);
            JSONArray notices = reply.optJSONArray("notices");
            if (notices != null && active()) for (int i=0; i<notices.length(); i++) reminder.accept(notices.getString(i));
            int status = reply.getInt("status");
            if (status < 200 || status >= 300) {
                JSONObject error = reply.getJSONObject("body").getJSONObject("error");
                throw new ApiError(status, error.getString("code"), error.getString("message"));
            }
            if (reply.has("bytes")) return Base64.decode(reply.getString("bytes"), Base64.DEFAULT);
            return reply.getJSONObject("body").toString().getBytes(StandardCharsets.UTF_8);
        } catch (ApiError error) {
            throw error;
        } catch (Exception | LinkageError failure) {
            if (BuildConfig.DEBUG) android.util.Log.e("ReviewWorkspace", "Local CRM failed", failure);
            throw new ApiError(0, "REVIEW_STORAGE", "The review workspace could not complete the request. Reopen it and retry.");
        }
    }
}
