package com.salesdrone.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import androidx.core.splashscreen.SplashScreen;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.telephony.PhoneNumberUtils;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;
import com.salesdrone.app.data.ApiError;
import com.salesdrone.app.data.LiveSession;
import com.salesdrone.app.data.ReviewSession;
import com.salesdrone.app.data.Result;
import com.salesdrone.app.data.WorkspaceApi;
import com.salesdrone.app.data.WorkspaceTool;
import com.salesdrone.app.telemetry.ProductAnalytics;
import com.salesdrone.app.telemetry.Telemetry;
import com.salesdrone.app.ui.SalesUi;
import org.json.JSONObject;

public final class MainActivity extends Activity implements SalesUi.Host {
    private static final int DIAL = 4201, WORKSPACE_TOOL = 4202;
    private LiveSession live;
    private ReviewSession review;
    private DemoWorkspace sample;
    private SalesUi ui;
    private CallReview callReview;
    private SharedPreferences mode;
    private FrameLayout frame;
    private boolean dark;
    private String dialLead;
    private int sessionGeneration;

    @Override
    protected void onCreate(Bundle saved) {
        SplashScreen.installSplashScreen(this);
        // Create the window on the UI thread before lifecycle callbacks let Session Replay inspect it.
        getWindow().getDecorView();
        super.onCreate(saved);
        mode = getSharedPreferences("workspace-mode", MODE_PRIVATE);
        live = ((SalesDroneApplication) getApplication()).liveSession();
        review = ((SalesDroneApplication) getApplication()).reviewSession();
        sample = new DemoWorkspace(this);
        ui = new SalesUi(this, this);
        callReview = new CallReview(
                this, (id, seconds, direction, time) -> ui.reviewCall(id, seconds, direction, time));
        if (saved != null)
            ui.restoreState(saved);
        if (saved == null)
            receive(getIntent());
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        }
        ui.start();
    }

    @Override
    public void setContentView(View content) {
        frame = new FrameLayout(this);
        // CRM fields and shared text are restored by the app only, never by the system view hierarchy.
        frame.setSaveFromParentEnabled(false);
        frame.addView(content);
        super.setContentView(frame);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            frame.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime()
                        | WindowInsets.Type.displayCutout());
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return WindowInsets.CONSUMED;
            });
            frame.requestApplyInsets();
        }
        appearance(dark);
    }
    @Override
    public void appearance(boolean useDark) {
        if (dark != useDark) setTheme(useDark ? R.style.SalesDroneDarkTheme : R.style.SalesDroneTheme);
        dark = useDark;
        int surface = useDark ? Color.rgb(17, 21, 29) : Color.WHITE;
        if (frame != null)
            frame.setBackgroundColor(surface);
        getWindow().setNavigationBarContrastEnforced(false);getWindow().setStatusBarContrastEnforced(false);
        getWindow().setStatusBarColor(surface);
        getWindow().setNavigationBarColor(surface);
        if (Build.VERSION.SDK_INT >= 30) {
            int flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null)
                controller.setSystemBarsAppearance(useDark ? 0 : flags, flags);
        } else
            getWindow().getDecorView().setSystemUiVisibility(useDark ? 0
                                                                     : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        receive(intent);
    }
    private void receive(Intent intent) {
        if (intent != null && "com.salesdrone.app.OPEN_INBOX".equals(intent.getAction())) {
            ui.openReminderInbox(); return;
        }
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())
                || !"text/plain".equals(intent.getType()))
            return;
        CharSequence text;
        try {
            text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        } catch (RuntimeException invalid) {
            return;
        }
        setIntent(new Intent(Intent.ACTION_MAIN));
        if (text == null || text.length() == 0)
            return;
        if (text.length() > 4000) {
            toast("Share up to 4,000 characters for one comment.");
            return;
        }
        ui.receiveSharedText(text.toString());
    }
    @Override public void openLeadTool(String id, String section, boolean dark) {
        startActivityForResult(new Intent(this, WorkspaceToolActivity.class).putExtra("tool", WorkspaceTool.LEAD_TOOLS.slug)
                .putExtra("lead",id).putExtra("section",section).putExtra("dark", dark), WORKSPACE_TOOL);
    }
    @Override public void openMail(String section, String record, boolean dark) {
        startActivityForResult(new Intent(this, WorkspaceToolActivity.class)
                .putExtra("tool", WorkspaceTool.EMAIL.slug).putExtra("section", section)
                .putExtra("record", record).putExtra("dark", dark), WORKSPACE_TOOL);
    }
    @Override public void openTool(WorkspaceTool tool, boolean dark) {
        startActivityForResult(new Intent(this, WorkspaceToolActivity.class)
                .putExtra("tool", tool.slug).putExtra("dark", dark), WORKSPACE_TOOL);
    }
    @Override
    public boolean isDemo() {
        return mode.getBoolean("demo", false);
    }
    @Override public boolean isReview() { return review.active(); }
    @Override public void startReview(Result<JSONObject> result) {
        sessionGeneration++;
        live.signOut();
        review.enter();
        ProductAnalytics.reviewWorkspace(true);
        identifyCurrentUser();
        review.profile(identifiedResult(result));
    }
    @Override public void resetReview(Runnable done) {
        if (!isReview()) return;
        review.invalidate();
        new Thread(() -> { review.reset(); runOnUiThread(done); }, "review-reset").start();
    }
    @Override
    public boolean configured() {
        return live.configured();
    }
    @Override
    public WorkspaceApi workspaceApi() {
        return isReview() ? review.api() : isDemo() ? sample : live.api();
    }
    @Override public void loadProfilePhoto(JSONObject identity, java.util.function.Consumer<android.graphics.Bitmap> display) {
        if (!isDemo() && !isReview()) live.loadProfilePhoto(identity, display);
    }
    @Override
    public void revalidate(Result<JSONObject> result) {
        live.restore(result);
    }
    @Override
    public void restore(Result<JSONObject> result) {
        if (isReview()) review.profile(identifiedResult(result));
        else if (isDemo())
            result.success(sample.profile());
        else
            live.restore(identifiedResult(result));
    }
    @Override
    public void startDemo(Result<JSONObject> result) {
        sessionGeneration++;
        review.leave();
        ProductAnalytics.reviewWorkspace(false);
        ReminderPush.forget(this);
        live.signOut();
        mode.edit().putBoolean("demo", true).apply();
        identifyCurrentUser();
        ProductAnalytics.event(ProductAnalytics.Event.DEMO_STARTED, true);
        result.success(sample.profile());
    }
    @Override
    public void signIn(Result<JSONObject> result) {
        review.leave();
        ProductAnalytics.reviewWorkspace(false);
        mode.edit().putBoolean("demo", false).apply();
        live.signIn(this, identifiedResult(result));
    }

    @Override
    public void acceptInvitation(String invitation, Result<JSONObject> result) {
        live.acceptInvitation(invitation, identifiedResult(result));
    }

    private void identifyCurrentUser() {
        Telemetry.identity(getApplicationContext(), isDemo() || isReview() ? null : live.signedInEmail());
    }
    private Result<JSONObject> identifiedResult(Result<JSONObject> delegate) {
        int requestedSession = sessionGeneration;
        return new Result<JSONObject>() {
            private boolean current() {
                return !isDestroyed() && !isFinishing() && requestedSession == sessionGeneration;
            }
            public void success(JSONObject profile) {
                if (!current())
                    return;
                identifyCurrentUser();
                delegate.success(profile);
            }
            public void failure(ApiError error) {
                if (!current())
                    return;
                identifyCurrentUser();
                delegate.failure(error);
            }
        };
    }
    @Override
    public void signOut() {
        sessionGeneration++;
        review.leave();
        ProductAnalytics.reviewWorkspace(false);
        dialLead = null;
        callReview.clear();
        ReminderPush.forget(this);
        mode.edit().remove("demo").apply();
        live.signOut();
        Telemetry.clearSession();
    }
    @Override
    public boolean diagnosticsAvailable() {
        return Telemetry.available();
    }
    @Override
    public boolean diagnosticsEnabled() {
        return Telemetry.enabled();
    }
    @Override
    public void diagnostics(boolean enabled) {
        Telemetry.setEnabled(enabled);
    }
    @Override
    public void action(String name) {
        try {
            Telemetry.action(Telemetry.Action.valueOf(name));
        } catch (
                IllegalArgumentException ignored) { /* Unrecognized UI actions have no telemetry mapping. */
        }
    }
    @Override
    public void dial(String phone, String leadId) {
        String number = dialable(phone);
        if (number == null) {
            toast("This lead needs a valid phone number.");
            return;
        }
        dialLead = leadId;
        try {
            startActivityForResult(
                    new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)), DIAL);
            ProductAnalytics.event(ProductAnalytics.Event.DIALER_OPENED, isDemo());
        } catch (ActivityNotFoundException | SecurityException e) {
            dialLead = null;
            toast("No dialer is available. You can still log a call.");
        }
    }
    private static String dialable(String phone) {
        if (phone == null || !phone.trim().matches("[+0-9][0-9(). +\\-]{2,39}"))
            return null;
        String number = PhoneNumberUtils.normalizeNumber(phone);
        return number.matches("\\+?[0-9]{3,20}") ? number : null;
    }
    @Override
    public boolean enterpriseCalls() {
        return BuildConfig.ENTERPRISE_CALLS && !isDemo() && !isReview() && live.hasUser();
    }
    @Override
    public void importCall(String leadId, String phone) {
        if (!enterpriseCalls())
            return;
        live.api().lead(leadId, new Result<JSONObject>() {
            public void success(JSONObject row) {
                if (isFinishing() || isDestroyed() || !enterpriseCalls())
                    return;
                String number = dialable(row.optString("phone"));
                if (number == null || !number.equals(dialable(phone)) || row.optBoolean("doNotContact")
                        || row.optBoolean("archived") || row.optBoolean("needsReview")) {
                    toast("Call import is unavailable for this lead.");
                    return;
                }
                callReview.open(leadId, number);
            }
            public void failure(ApiError error) {
                if (!isFinishing() && !isDestroyed())
                    toast("Could not verify current lead access.");
            }
        });
    }
    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code == CallReview.PERMISSION)
            callReview.permission(enterpriseCalls() && grants.length > 0
                    && grants[0] == PackageManager.PERMISSION_GRANTED);
    }
    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == WORKSPACE_TOOL) {
            ui.returnedFromTool(result == RESULT_OK && data != null ? data.getStringExtra("action") : "",
                    result == RESULT_OK && data != null ? data.getStringExtra("record") : "");
        } else if (request == DIAL && dialLead != null) {
            String id = dialLead;
            dialLead = null;
            ui.resumeCall(id);
        }
    }
    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (ui != null)
            ui.onConfigurationChanged();
    }
    @Override
    protected void onPostResume() {
        super.onPostResume();
        ui.setForeground(true);
    }
    @Override
    protected void onPause() {
        ui.setForeground(false);
        super.onPause();
    }
    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        ui.saveState(state);
    }
    @Override
    protected void onDestroy() {
        if (ui != null) ui.release();
        if (callReview != null)
            callReview.clear();
        super.onDestroy();
    }
    @SuppressLint("GestureBackNavigation")
    @Override
    public void onBackPressed() {
        goBack();
    }
    private void goBack() {
        if (ui == null || !ui.back())
            finish();
    }
    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }
}
