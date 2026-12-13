package com.salesdrone.app;

import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.*;
import android.view.*;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

import com.salesdrone.app.data.*;
import com.salesdrone.app.telemetry.*;
import com.salesdrone.app.ui.NativeWorkspace;

import org.json.*;

import java.util.*;
import java.util.function.Consumer;

/** Account-bound host for the native workspace destinations. */
public final class WorkspaceToolActivity extends ComponentActivity {
    public record Document(String name, String mime, byte[] bytes) {}

    public WorkspaceTool tool;
    public String leadId, section;
    public boolean demo, dark;
    public JSONObject profile, fields = new JSONObject(), sampleData = new JSONObject();
    private LiveSession session;
    private ReviewSession reviewer;
    private boolean review;
    private SalesDroneApi api;
    private DemoWorkspace sample;
    private NativeWorkspace ui;
    private WorkspaceDocuments documents;
    private boolean visible, verified, started;
    private int epoch;
    private String owner;
    private final Set<String> activities = new HashSet<>();
    private int pickerCode, pickerStatus;
    private Intent pickerData;
    private Runnable permissionDone;

    @Override
    public void onCreate(Bundle state) {
        dark = getIntent().getBooleanExtra("dark", false);
        setTheme(dark ? R.style.SalesDroneDarkTheme : R.style.SalesDroneTheme);
        super.onCreate(state);
        tool = WorkspaceTool.from(getIntent().getStringExtra("tool"));
        leadId = getIntent().getStringExtra("lead");
        section = getIntent().getStringExtra("section");
        if (tool == null
                || tool == WorkspaceTool.LEAD_TOOLS
                        && (leadId == null
                                || !leadId.matches("[A-Za-z0-9_:-]{1,128}")
                                || !Arrays.asList("score", "files", "manage", "timeline", "tasks")
                                        .contains(section))) {
            finish();
            return;
        }
        if (tool == WorkspaceTool.DEVELOPER)
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        demo = getSharedPreferences("workspace-mode", MODE_PRIVATE).getBoolean("demo", false);
        if (demo) sample = new DemoWorkspace(this);
        session = ((SalesDroneApplication) getApplication()).liveSession();
        reviewer = ((SalesDroneApplication) getApplication()).reviewSession();
        review = reviewer.active();
        ui = new NativeWorkspace(this);
        documents = new WorkspaceDocuments(this, ui::error);
        getWindow().setNavigationBarContrastEnforced(false);
        getWindow().setStatusBarContrastEnforced(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        var bars =
                androidx.core.view.WindowCompat.getInsetsController(
                        getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(!dark);
        bars.setAppearanceLightNavigationBars(!dark);
        getOnBackPressedDispatcher()
                .addCallback(
                        this,
                        new OnBackPressedCallback(true) {
                            @Override
                            public void handleOnBackPressed() {
                                ui.back();
                            }
                        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        if (ui != null) verify();
    }

    public void verify() {
        if (review != reviewer.active() || demo
                != getSharedPreferences("workspace-mode", MODE_PRIVATE).getBoolean("demo", false)) {
            finish();
            return;
        }
        final int generation = ++epoch;
        if (demo) accept(sample.profile());
        else {
            ui.cover(true);
            Result<JSONObject> callback = new Result<>() {
                        public void success(JSONObject p) {
                            if (visible && epoch == generation) accept(p);
                        }

                        public void failure(ApiError e) {
                            if (visible && epoch == generation) deny(e.getMessage());
                        }
                    };
            if (review) reviewer.profile(callback);
            else session.restore(callback);
        }
    }

    private void accept(JSONObject p) {
        if (!tool.available(p, demo)) {
            deny("Your workspace access has changed.");
            return;
        }
        JSONObject member = p.optJSONObject("member"), id = p.optJSONObject("identity");
        String stamp =
                (id == null ? "" : id.optString("uid"))
                        + "/"
                        + member.optString("role")
                        + "/"
                        + member.optString("scope")
                        + "/"
                        + member.optInt("accessPolicyVersion")
                        + "/"
                        + member.optJSONArray("capabilities")
                        + "/"
                        + member.optJSONObject("leadFeatureAccess")
                        + "/"
                        + p.optBoolean("emailBeta");
        if (owner != null && !owner.equals(stamp)) {
            finish();
            return;
        }
        owner = stamp;
        profile = p;
        verified = true;
        if (!demo) api = review ? reviewer.api() : session.api();
        if (started) {
            ui.resumeVerified();
            deliverPicker();
            return;
        }
        if (tool.needsFields || "timeline".equals(section)) {
            data().fieldOptions(
                            guard(
                                    f -> {
                                        fields = f;
                                        loadSample();
                                    },
                                    ui::accessError));
        } else loadSample();
    }

    private void loadSample() {
        if (demo)
            sample.reportSample(
                    guard(
                            data -> {
                                sampleData = data;
                                open();
                            },
                            ui::accessError));
        else open();
    }

    private void open() {
        started = true;
        ui.cover(false);
        ui.open();
        Telemetry.workspaceView(tool.title);
        ProductAnalytics.workspaceScreen(tool, demo);
        deliverPicker();
    }

    private void deny(String reason) {
        verified = false;
        started = false;
        if (documents != null) documents.clear();
        ui.accessError(reason);
    }

    @Override
    protected void onStop() {
        visible = false;
        verified = false;
        epoch++;
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (documents != null) documents.clear();
        super.onDestroy();
    }

    public boolean active() {
        return visible && verified && !isFinishing() && !isDestroyed();
    }
    public boolean isReview() { return review; }

    public boolean has(String capability) {
        return WorkspaceTool.has(profile.optJSONObject("member"), capability);
    }

    public boolean admin() {
        return !demo && "Admin".equals(profile.optJSONObject("member").optString("role"));
    }

    public boolean feature(String key) {
        JSONObject access = profile.optJSONObject("member").optJSONObject("leadFeatureAccess");
        return demo || access == null || access.optBoolean(key, true);
    }

    public void mailRecipient(String id, Consumer<JSONObject> loaded) {
        if (!active() || tool != WorkspaceTool.EMAIL || !tool.available(profile, demo)) return;
        data().lead(id, guard(lead -> {
            if (lead.optBoolean("archived") || lead.optBoolean("doNotContact") || lead.optBoolean("needsReview")) {
                ui.accessError("Contact details must be reviewed before sending email.");
                return;
            }
            loaded.accept(lead);
        }, ui::accessError));
    }

    private WorkspaceApi data() {
        return demo ? sample : api;
    }

    public <T> Result<T> guard(Consumer<T> ok, Consumer<String> fail) {
        var stamp = owner;
        return new Result<>() {
            public void success(T value) {
                if (active() && Objects.equals(stamp, owner)) ok.accept(value);
            }

            public void failure(ApiError e) {
                if (active() && Objects.equals(stamp, owner)) {
                    fail.accept(e.getMessage());
                    if (e.status == 401
                            || e.status == 403
                                    && ("STALE_ACCESS".equals(e.code)
                                            || "FORBIDDEN".equals(e.code))) deny(e.getMessage());
                }
            }
        };
    }

    public void request(
            String method, String path, JSONObject body, String key, Result<JSONObject> callback) {
        if (!active() || tool.route(method, path) == null) {
            callback.failure(new ApiError(403, "SCOPE", "This action is unavailable here."));
            return;
        }
        String route = android.net.Uri.parse(path).getPath();
        String[] parts = route.split("/");
        if (tool == WorkspaceTool.LEAD_TOOLS
                && (route.startsWith("/leads/") && !leadId.equals(parts[2])
                        || route.startsWith("/activities/") && !activities.contains(parts[2]))) {
            callback.failure(new ApiError(403, "SCOPE", "Reopen this lead to continue."));
            return;
        }
        Result<JSONObject> record =
                new Result<>() {
                    public void success(JSONObject value) {
                        if (tool == WorkspaceTool.LEAD_TOOLS && route.endsWith("/activities")) {
                            JSONArray list = value.optJSONArray("items");
                            if (list != null)
                                for (int i = 0; i < list.length(); i++)
                                    activities.add(list.optJSONObject(i).optString("id"));
                        }
                        callback.success(value);
                    }

                    public void failure(ApiError e) {
                        callback.failure(e);
                    }
                };
        if (demo) {
            DemoTools.request(this, sample, method, path, body, record);
            return;
        }
        api.workspaceRequest(tool, method, path, body, key, record);
    }

    public void jump(String action, String id) {
        setResult(RESULT_OK, new Intent().putExtra("action", action).putExtra("record", id));
        finish();
    }

    public void openSettings(WorkspaceTool next) {
        if (next.available(profile, demo))
            startActivity(
                    new Intent(this, WorkspaceToolActivity.class)
                            .putExtra("tool", next.slug)
                            .putExtra("dark", dark));
    }

    public void file(String id, byte[] upload, Result<byte[]> done) {
        if (active() && !demo && tool == WorkspaceTool.LEAD_TOOLS && "files".equals(section))
            api.fileContent(leadId, id, upload, done);
    }

    public void pick(String[] types, Consumer<Document> done) {
        if (active())
            documents.open(
                    types,
                    doc -> {
                        if (active()) done.accept(doc);
                    });
    }

    public void save(String name, String type, byte[] bytes) {
        if (active())
            documents.create(
                    name,
                    type,
                    bytes,
                    () -> {
                        if (active()) ui.notice("File saved");
                    });
    }

    public void device(String id, Runnable done) {
        if (!active() || demo || tool != WorkspaceTool.DEVICES) return;
        if (review && id != null) {
            api.workspaceRequest(WorkspaceTool.DEVICES, "DELETE", "/devices/" + id, null, null, guard(v -> done.run(), ui::error));
            return;
        }
        if (id != null) {
            ReminderPush.revoke(this, api, id, guard(v -> done.run(), ui::error));
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            permissionDone = done;
            requestPermissions(new String[] {android.Manifest.permission.POST_NOTIFICATIONS}, 3203);
        } else registerDevice(done);
    }

    private void registerDevice(Runnable done) {
        if (!review) { ReminderPush.register(this, api, guard(v -> done.run(), ui::error)); return; }
        var prefs = getSharedPreferences("review-notifications", MODE_PRIVATE);
        String id = prefs.getString("installation", null);
        if (id == null) {
            id = UUID.randomUUID().toString();
            prefs.edit().putString("installation", id).apply();
        }
        Map<String, String> values = new HashMap<>();
        values.put("id", id);
        values.put("token", "local-review-device-" + id);
        values.put("label", "Review device · " + Build.MODEL);
        api.workspaceRequest(WorkspaceTool.DEVICES, "POST", "/devices", new JSONObject(values), null, guard(v -> done.run(), ui::error));
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] grants) {
        super.onRequestPermissionsResult(code, names, grants);
        if (code == 3203 && permissionDone != null && active()) {
            Runnable done = permissionDone;
            permissionDone = null;
            if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED)
                registerDevice(done);
            else ui.error("Allow notifications to receive reminders on this device.");
        }
    }

    @Override
    protected void onActivityResult(int code, int status, Intent data) {
        super.onActivityResult(code, status, data);
        if (code == WorkspaceDocuments.OPEN || code == WorkspaceDocuments.CREATE) {
            pickerCode = code;
            pickerStatus = status;
            pickerData = data;
            deliverPicker();
        }
    }

    private void deliverPicker() {
        if (!active() || pickerCode == 0) return;
        int code = pickerCode;
        pickerCode = 0;
        documents.returned(code, pickerStatus, pickerData);
        pickerData = null;
    }
}
