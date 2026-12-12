package com.salesdrone.app;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.*;
import android.widget.*;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.webkit.*;

import com.salesdrone.app.data.*;
import com.salesdrone.app.telemetry.ProductAnalytics;
import com.salesdrone.app.telemetry.Telemetry;

import org.json.*;

import java.io.ByteArrayInputStream;
import java.util.Collections;
import java.util.function.Consumer;

/**
 * Hosts pinned first-party workspace components using the existing native sign-in and API client.
 */
public final class WorkspaceToolActivity extends ComponentActivity {
    private static final String ORIGIN = "https://appassets.androidplatform.net";
    private static final String START = ORIGIN + "/workspace/index.html";
    private WorkspaceTool tool;
    private LiveSession session;
    private SalesDroneApi api;
    private DemoWorkspace sample;
    private WorkspaceDocuments documents;
    private LeadFilesTransfer transfers;
    private String leadId, section;
    private final java.util.HashSet<String> activities = new java.util.HashSet<>();
    private LinearLayout layout;
    private WebView view;
    private FrameLayout viewport;
    private LinearLayout loading;
    private boolean rendered;
    private JSONObject options, profile;
    private boolean demo, dark, dirty, editingBusy, lookup, visible, verified;
    private int generation, writes;
    private String accessStamp;
    private Intent pickerData;
    private int pickerRequest, pickerStatus;
    private Result<JSONObject> pushPermission;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        tool = WorkspaceTool.from(getIntent().getStringExtra("tool"));
        if (tool == null) {
            finish();
            return;
        }
        leadId = getIntent().getStringExtra("lead");
        section = getIntent().getStringExtra("section");
        if (tool == WorkspaceTool.LEAD_TOOLS
                && (leadId == null
                        || !leadId.matches("[A-Za-z0-9_:-]{1,128}")
                        || !java.util.Arrays.asList("score", "files", "manage", "timeline", "tasks")
                                .contains(section))) {
            finish();
            return;
        }
        if (tool == WorkspaceTool.DEVELOPER)
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        session = ((SalesDroneApplication) getApplication()).liveSession();
        demo = getSharedPreferences("workspace-mode", MODE_PRIVATE).getBoolean("demo", false);
        if (demo) sample = new DemoWorkspace(this);
        dark = getIntent().getBooleanExtra("dark", false);
        documents = new WorkspaceDocuments(this);
        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(dark ? 0xff121b27 : 0xfff6f5f0);
        layout.setOnApplyWindowInsetsListener(
                (v, insets) -> {
                    if (Build.VERSION.SDK_INT >= 30) {
                        var b =
                                insets.getInsets(
                                        WindowInsets.Type.systemBars()
                                                | WindowInsets.Type.displayCutout()
                                                | WindowInsets.Type.ime());
                        v.setPadding(b.left, b.top, b.right, b.bottom);
                    } else
                        v.setPadding(
                                insets.getSystemWindowInsetLeft(),
                                insets.getSystemWindowInsetTop(),
                                insets.getSystemWindowInsetRight(),
                                insets.getSystemWindowInsetBottom());
                    return insets;
                });
        layout.setSaveFromParentEnabled(false);
        setContentView(layout);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            int bars =
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(dark ? 0 : bars, bars);
        } else
            getWindow()
                    .getDecorView()
                    .setSystemUiVisibility(
                            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                    | (dark
                                            ? 0
                                            : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                                                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        Button back = new Button(this, null, android.R.attr.borderlessButtonStyle);
        back.setAllCaps(false);
        back.setText("‹  Back");
        back.setContentDescription("Back to workspace");
        back.setTextColor(dark ? 0xffa9cfff : 0xff134784);
        back.setOnClickListener(v -> leave());
        bar.addView(back, -2, dp(52));
        TextView name = new TextView(this);
        name.setText(demo ? "Demo workspace" : "SalesDrone");
        name.setTextColor(dark ? 0xffeaf1fb : 0xff182b45);
        name.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        name.setPadding(0, 0, dp(18), 0);
        bar.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        layout.addView(bar, -1, -2);
        viewport = new FrameLayout(this);
        layout.addView(viewport, new LinearLayout.LayoutParams(-1, 0, 1));
        loading = new LinearLayout(this);
        loading.setGravity(Gravity.CENTER);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.addView(new ProgressBar(this), dp(28), dp(28));
        TextView status = new TextView(this);
        status.setText("Opening " + tool.title + "…");
        status.setTextColor(dark ? 0xffeaf1fb : 0xff182b45);
        status.setPadding(0, dp(10), 0, 0);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        loading.addView(status);
        viewport.addView(loading, -1, -1);
        getOnBackPressedDispatcher()
                .addCallback(
                        this,
                        new OnBackPressedCallback(true) {
                            @Override
                            public void handleOnBackPressed() {
                                leave();
                            }
                        });
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        if (tool == null) return;
        if (demo
                != getSharedPreferences("workspace-mode", MODE_PRIVATE).getBoolean("demo", false)) {
            finish();
            return;
        }
        if (demo) acceptProfile(sample.profile());
        else {
            verified = false;
            if (view != null) {
                view.setVisibility(View.INVISIBLE);
                loading.setVisibility(View.VISIBLE);
            }
            session.restore(callback(this::acceptProfile, this::showFailure));
        }
    }

    @Override
    protected void onStop() {
        visible = false;
        verified = false;
        super.onStop();
    }

    private void acceptProfile(JSONObject current) {
        if (!visible || isFinishing() || isDestroyed()) return;
        if (!tool.available(current, demo)) {
            showFailure("Your workspace access changed.");
            return;
        }
        JSONObject member = current.optJSONObject("member");
        String stamp =
                current.optJSONObject("identity").optString("uid")
                        + "/"
                        + member.toString()
                        + "/"
                        + current.optBoolean("emailBeta");
        if (accessStamp != null && !accessStamp.equals(stamp)) {
            finish();
            return;
        }
        accessStamp = stamp;
        profile = current;
        verified = true;
        if (view != null) {
            view.setVisibility(View.VISIBLE);
            loading.setVisibility(rendered ? View.GONE : View.VISIBLE);
            deliverPicker();
            return;
        }
        if (lookup) return;
        lookup = true;
        if (!demo) api = session.api();
        options = new JSONObject();
        try {
            JSONObject pref = current.optJSONObject("preferences");
            JSONObject access = member.optJSONObject("leadFeatureAccess");
            options.put("tool", tool.slug)
                    .put("demo", demo)
                    .put("dark", dark)
                    .put("uid", current.optJSONObject("identity").optString("uid"))
                    .put("admin", !demo && "Admin".equals(member.optString("role")))
                    .put(
                            "intelligence",
                            demo || access == null || access.optBoolean("intelligence", true))
                    .put("timezone", pref == null ? "UTC" : pref.optString("timezone", "UTC"))
                    .put(
                            "canExport",
                            demo
                                    || (access != null && access.has("export")
                                            ? access.optBoolean("export")
                                            : current.optJSONObject("workspaceSettings") == null
                                                    || current.optJSONObject("workspaceSettings")
                                                            .optBoolean("exportsEnabled", true)))
                    .put("capabilities", member.optJSONArray("capabilities"))
                    .put(
                            "firstName",
                            current.optJSONObject("identity")
                                    .optString("name", "")
                                    .split(" ", 2)[0]);
        } catch (JSONException e) {
            showFailure("The workspace profile could not be read.");
            return;
        }
        loadOptions();
    }

    private void loadOptions() {
        if (tool == WorkspaceTool.LEAD_TOOLS && !options.has("lead")) {
            (demo ? (WorkspaceApi) sample : api)
                    .lead(
                            leadId,
                            callback(
                                    lead -> {
                                        try {
                                            options.put("lead", lead).put("section", section);
                                        } catch (JSONException e) {
                                            throw new IllegalStateException(e);
                                        }
                                        if (!demo) transfers = new LeadFilesTransfer(leadId, api);
                                        loadOptions();
                                    },
                                    this::showFailure));
        } else if ((tool.needsFields || "timeline".equals(section)) && !options.has("fields")) {
            (demo ? (WorkspaceApi) sample : api)
                    .fieldOptions(
                            callback(
                                    fields -> {
                                        try {
                                            options.put("fields", fields);
                                        } catch (JSONException e) {
                                            throw new IllegalStateException(e);
                                        }
                                        loadOptions();
                                    },
                                    this::showFailure));
        } else if (demo
                && (tool == WorkspaceTool.TEAM
                        || tool == WorkspaceTool.DASHBOARD
                        || tool == WorkspaceTool.WORKSHEET)
                && !options.has("sample")) {
            sample.reportSample(
                    callback(
                            data -> {
                                try {
                                    options.put("sample", data);
                                } catch (JSONException e) {
                                    throw new IllegalStateException(e);
                                }
                                loadOptions();
                            },
                            this::showFailure));
        } else {
            lookup = false;
            if (visible && verified) openView();
        }
    }

    private <T> Result<T> callback(Consumer<T> ok, Consumer<String> fail) {
        int current = generation;
        return new Result<>() {
            public void success(T t) {
                if (current == generation && !isFinishing() && !isDestroyed()) ok.accept(t);
            }

            public void failure(ApiError e) {
                if (current == generation && !isFinishing() && !isDestroyed())
                    fail.accept(e.getMessage());
            }
        };
    }

    private void showFailure(String message) {
        verified = false;
        lookup = false;
        if (view != null) {
            viewport.removeView(view);
            view.destroy();
            view = null;
        }
        if (!visible || isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this)
                .setTitle("Workspace unavailable")
                .setMessage(message)
                .setPositiveButton("Back", (dialog, which) -> finish())
                .setOnCancelListener(dialog -> finish())
                .show();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void openView() {
        android.content.pm.PackageInfo renderer = WebViewCompat.getCurrentWebViewPackage(this);
        int major = 0;
        try {
            if (renderer != null) major = Integer.parseInt(renderer.versionName.split("\\.")[0]);
        } catch (NumberFormatException ignored) {
        }
        if (major < 107
                || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            showFailure("Update Android System WebView or Chrome to open workspace tools.");
            return;
        }
        WebViewAssetLoader loader =
                new WebViewAssetLoader.Builder()
                        .addPathHandler(
                                "/workspace/",
                                path -> {
                                    if (!path.matches("(index\\.html|assets/[A-Za-z0-9._-]+)"))
                                        return blocked();
                                    WebResourceResponse response =
                                            new WebViewAssetLoader.AssetsPathHandler(this)
                                                    .handle("workspace/" + path);
                                    return response == null ? blocked() : response;
                                })
                        .build();
        view = new WebView(this);
        view.setSaveEnabled(false);
        view.setBackgroundColor(dark ? 0xff121b27 : 0xfff6f5f0);
        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setTextZoom(
                Math.max(100, Math.round(100 * getResources().getConfiguration().fontScale)));
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false);
        view.setWebViewClient(
                new WebViewClient() {
                    @Override
                    public WebResourceResponse shouldInterceptRequest(
                            WebView v, WebResourceRequest req) {
                        WebResourceResponse local = loader.shouldInterceptRequest(req.getUrl());
                        return local == null ? blocked() : local;
                    }

                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                        if (tool == WorkspaceTool.DEVELOPER
                                && req.hasGesture()
                                && "/api/docs".equals(req.getUrl().getPath())) {
                            try {
                                startActivity(
                                        new Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse(
                                                        "https://sales-drone-avinya.firebaseapp.com/api/docs")));
                            } catch (android.content.ActivityNotFoundException e) {
                                Toast.makeText(
                                                WorkspaceToolActivity.this,
                                                "No browser is available.",
                                                Toast.LENGTH_SHORT)
                                        .show();
                            }
                        }
                        return true;
                    }

                    @Override
                    public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                        showFailure("The workspace view closed. Reopen the tool to continue.");
                        return true;
                    }
                });
        view.setWebChromeClient(
                new WebChromeClient() {
                    @Override
                    public boolean onShowFileChooser(
                            WebView v, ValueCallback<Uri[]> callback, FileChooserParams p) {
                        if ((tool == WorkspaceTool.IMPORTS
                                        || tool == WorkspaceTool.LEAD_TOOLS
                                                && "files".equals(section))
                                && verified)
                            return documents.pick(callback, tool == WorkspaceTool.LEAD_TOOLS);
                        callback.onReceiveValue(null);
                        return true;
                    }
                });
        WebViewCompat.addWebMessageListener(
                view,
                "SalesDroneWorkspace",
                Collections.singleton(ORIGIN),
                (v, message, source, mainFrame, reply) -> {
                    if (!mainFrame
                            || !ORIGIN.equals(source.toString())
                            || v.getUrl() == null
                            || !START.equals(
                                    Uri.parse(v.getUrl())
                                            .buildUpon()
                                            .fragment(null)
                                            .build()
                                            .toString())
                            || message.getType() != WebMessageCompat.TYPE_STRING) return;
                    dispatch(message.getData(), reply);
                });
        viewport.addView(view, 0, new FrameLayout.LayoutParams(-1, -1));
        view.loadUrl(START);
        WebView opening = view;
        view.postDelayed(
                () -> {
                    if (view == opening
                            && visible
                            && verified
                            && !rendered
                            && !isFinishing()
                            && !isDestroyed())
                        showFailure(
                                "The workspace screen could not start. Reopen it or update Android"
                                    + " System WebView.");
                },
                20000);
        Telemetry.workspaceView(tool.title);
        ProductAnalytics.workspaceScreen(tool, demo);
    }

    private static WebResourceResponse blocked() {
        return new WebResourceResponse(
                "text/plain",
                "UTF-8",
                403,
                "Forbidden",
                Collections.emptyMap(),
                new ByteArrayInputStream(new byte[0]));
    }

    private void dispatch(String raw, JavaScriptReplyProxy reply) {
        if (raw == null || raw.length() > 12 * 1024 * 1024) return;
        try {
            JSONObject message = new JSONObject(raw);
            int id = message.getInt("id");
            String action = message.getString("action");
            int current = generation;
            Result<JSONObject> result =
                    new Result<>() {
                        private void send(JSONObject response) {
                            if (current == generation
                                    && view != null
                                    && !isFinishing()
                                    && !isDestroyed()) reply.postMessage(response.toString());
                        }

                        public void success(JSONObject data) {
                            try {
                                send(new JSONObject().put("id", id).put("data", data));
                            } catch (JSONException ignored) {
                            }
                        }

                        public void failure(ApiError e) {
                            try {
                                send(
                                        new JSONObject()
                                                .put("id", id)
                                                .put(
                                                        "error",
                                                        new JSONObject()
                                                                .put("message", e.getMessage())
                                                                .put("status", e.status)
                                                                .put("code", e.code)));
                            } catch (JSONException ignored) {
                            }
                        }
                    };
            if (!visible || !verified) {
                result.failure(new ApiError(403, "INACTIVE", "Return to the workspace and retry."));
                return;
            }
            switch (action) {
                case "open" -> result.success(options);
                case "ready" -> {
                    rendered = true;
                    loading.setVisibility(View.GONE);
                    result.success(new JSONObject());
                }
                case "request" -> request(message, result);
                case "lead", "task", "newLead", "tasks" -> {
                    String record = message.optString("record", "");
                    if ((action.equals("lead") || action.equals("task"))
                            && !record.matches("[A-Za-z0-9_.:-]{1,128}")) return;
                    setResult(
                            RESULT_OK,
                            new Intent().putExtra("action", action).putExtra("record", record));
                    finish();
                }
                case "archived" -> {
                    if (tool == WorkspaceTool.LEAD_TOOLS) {
                        setResult(RESULT_OK, new Intent().putExtra("action", "archived"));
                        finish();
                    }
                }
                case "attachmentUpload",
                        "attachmentDownload",
                        "attachmentAppend",
                        "attachmentCommit",
                        "attachmentRead",
                        "attachmentRelease" -> {
                    if (tool == WorkspaceTool.LEAD_TOOLS
                            && "files".equals(section)
                            && transfers != null) transfers.run(action, message, result);
                }
                case "editing" -> {
                    dirty = message.optBoolean("dirty");
                    editingBusy = message.optBoolean("busy");
                    result.success(null);
                }
                case "setting" -> {
                    WorkspaceTool next = WorkspaceTool.from(message.optString("tool"));
                    if (tool == WorkspaceTool.FIELDS
                            && (next == WorkspaceTool.FIELD_ORDER
                                    || next == WorkspaceTool.HEADER)) {
                        startActivity(
                                new Intent(this, WorkspaceToolActivity.class)
                                        .putExtra("tool", next.slug)
                                        .putExtra("dark", dark));
                        result.success(null);
                    }
                }
                case "registerPush" -> {
                    if (tool != WorkspaceTool.DEVICES || demo) return;
                    if (Build.VERSION.SDK_INT >= 33
                            && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        pushPermission = result;
                        requestPermissions(
                                new String[] {android.Manifest.permission.POST_NOTIFICATIONS},
                                3203);
                    } else ReminderPush.register(this, api, result);
                }
                case "revokePush" -> {
                    String device = message.optString("device");
                    if (tool == WorkspaceTool.DEVICES
                            && !demo
                            && device.matches("[a-zA-Z0-9-]{1,128}"))
                        ReminderPush.revoke(this, api, device, result);
                }
                case "fileStart" -> {
                    if (tool == WorkspaceTool.IMPORTS
                            || tool == WorkspaceTool.WORKSHEET
                            || tool == WorkspaceTool.LEAD_TOOLS)
                        documents.start(
                                message.getString("name"),
                                tool == WorkspaceTool.LEAD_TOOLS,
                                result);
                }
                case "fileChunk", "fileEnd" -> {
                    if (tool == WorkspaceTool.IMPORTS
                            || tool == WorkspaceTool.WORKSHEET
                            || tool == WorkspaceTool.LEAD_TOOLS)
                        documents.chunk(
                                message.getString("handle"),
                                message.optString("chunk"),
                                "fileEnd".equals(action),
                                result);
                }
                default ->
                        result.failure(
                                new ApiError(
                                        400, "ACTION", "This workspace action is unavailable."));
            }
        } catch (JSONException ignored) {
            /* Only schema-valid messages are dispatched. */
        }
    }

    private void request(JSONObject message, Result<JSONObject> result) {
        String method = message.optString("method"), path = message.optString("path");
        if (tool == WorkspaceTool.LEAD_TOOLS && path.startsWith("/leads/")) {
            String record =
                    Uri.parse(path).getPathSegments().size() >= 2
                            ? Uri.parse(path).getPathSegments().get(1)
                            : "";
            if (!leadId.equals(record)) {
                result.failure(new ApiError(403, "SCOPE", "Open this lead first."));
                return;
            }
        }
        if (tool == WorkspaceTool.LEAD_TOOLS
                && path.startsWith("/activities/")
                && (Uri.parse(path).getPathSegments().size() != 3
                        || !activities.contains(Uri.parse(path).getPathSegments().get(1)))) {
            result.failure(new ApiError(403, "SCOPE", "Refresh the lead timeline."));
            return;
        }
        if (demo || tool.route(method, path) == null) {
            result.failure(
                    new ApiError(
                            403, "FORBIDDEN", "This operation is unavailable in this workspace."));
            return;
        }
        if (tool == WorkspaceTool.DEVICES
                && !(method.equals("GET") || path.matches("/devices/[A-Za-z0-9-]+/test"))) {
            result.failure(new ApiError(403, "FORBIDDEN", "Use the device registration controls."));
            return;
        }
        boolean write = !method.equals("GET");
        if (write) writes++;
        api.workspaceRequest(
                tool,
                method,
                path,
                message.optJSONObject("body"),
                message.isNull("key") ? null : message.optString("key"),
                new Result<>() {
                    public void success(JSONObject value) {
                        if (write) writes--;
                        if (tool == WorkspaceTool.LEAD_TOOLS
                                && Uri.parse(path)
                                        .getPath()
                                        .equals("/leads/" + leadId + "/activities")) {
                            JSONArray rows = value.optJSONArray("items");
                            if (rows != null)
                                for (int i = 0; i < rows.length(); i++) {
                                    JSONObject row = rows.optJSONObject(i);
                                    if (row != null) activities.add(row.optString("id"));
                                }
                        }
                        if (tool == WorkspaceTool.DEVICES && value.optJSONArray("items") != null) {
                            JSONArray devices = value.optJSONArray("items");
                            for (int i = 0; i < devices.length(); i++) {
                                JSONObject device = devices.optJSONObject(i);
                                if (device != null) device.remove("token");
                            }
                        }
                        result.success(value);
                    }

                    public void failure(ApiError e) {
                        if (write) writes--;
                        result.failure(e);
                        if (e.status == 401
                                || e.status == 403
                                        && ("FORBIDDEN".equals(e.code)
                                                || "STALE_ACCESS".equals(e.code)))
                            showFailure(e.getMessage());
                    }
                });
    }

    private void leave() {
        if (view == null) {
            finish();
            return;
        }
        if (writes > 0 || editingBusy) {
            Toast.makeText(this, "Finishing the current request.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!rendered) {
            finish();
            return;
        }
        view.evaluateJavascript(
                "window.dispatchEvent(new Event('salesdrone-back',{cancelable:true}))",
                value -> {
                    if ("false".equals(value)) return;
                    if (!dirty) finish();
                    else
                        new AlertDialog.Builder(this)
                                .setTitle("Discard unsaved changes?")
                                .setNegativeButton("Keep editing", null)
                                .setPositiveButton("Discard", (d, b) -> finish())
                                .show();
                });
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] names, int[] grants) {
        super.onRequestPermissionsResult(request, names, grants);
        if (request == 3203 && pushPermission != null) {
            Result<JSONObject> result = pushPermission;
            pushPermission = null;
            ReminderPush.register(this, api, result);
        }
    }

    @Override
    protected void onActivityResult(int request, int status, Intent data) {
        super.onActivityResult(request, status, data);
        pickerData = data;
        pickerRequest = request;
        pickerStatus = status;
        deliverPicker();
    }

    private void deliverPicker() {
        if (!verified || !visible || documents == null || pickerRequest == 0) return;
        documents.returned(pickerRequest, pickerStatus, pickerData);
        pickerRequest = 0;
        pickerData = null;
    }

    @Override
    protected void onDestroy() {
        generation++;
        if (transfers != null) transfers.clear();
        if (documents != null) documents.cancel();
        if (view != null) {
            viewport.removeView(view);
            view.destroy();
            view = null;
        }
        super.onDestroy();
    }
}
