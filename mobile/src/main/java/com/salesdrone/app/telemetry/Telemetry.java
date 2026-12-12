package com.salesdrone.app.telemetry;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

import com.dynatrace.agent.api.HttpRequestEventData;
import com.dynatrace.agent.api.TraceContext;
import com.dynatrace.android.agent.Dynatrace;
import com.dynatrace.android.agent.conf.DataCollectionLevel;
import com.dynatrace.android.agent.conf.UserPrivacyOptions;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.UUID;
import java.util.regex.Pattern;

/** Consent, identity and business operations accompanying automatic OneAgent instrumentation. */
public final class Telemetry {
    private static final String API_HOST = "sales-drone-avinya.firebaseapp.com";
    private static final String API_PATH = "/api/v1";
    private static final String CONSENT = "usageSharing";
    private static Context app;
    private static SharedPreferences preferences;
    private static String deviceTag;
    private static String identity;
    private static boolean sharing;
    private static long generation;
    private static long loginEpoch;

    private Telemetry() {}

    public enum Action {
        OPEN_TODAY("Open Today", "Today"), OPEN_LEADS("Open leads", "Leads"),
        OPEN_REVIEW("Open review", "Review"), OPEN_TASKS("Open tasks", "Tasks"),
        OPEN_LEAD("Open lead", "Lead"), OPEN_WORKSPACE("Open workspace", "Workspace"),
        OPEN_CREATE_LEAD("Create lead", "New lead"), OPEN_EDIT_LEAD("Edit lead", "Edit lead"),
        OPEN_CREATE_TASK("Create task", "New task"), OPEN_EDIT_TASK("Edit task", "Edit task"),
        SAVE_LEAD("Save lead"), CREATE_TASK("Save task"),
        DIAL("Open dialer"), REVIEW_MESSAGE("Review shared message"),
        LOG_CALL("Log call"), SAVE_COMMENT("Save comment"), SAVE_CALL("Save call"),
        UPDATE_TASK("Update task"), SIGN_IN("Sign in");

        final String title;
        final String view;
        Action(String title) { this(title, null); }
        Action(String title, String view) { this.title = title; this.view = view; }
    }

    public static void initialize(Context context) { initialize(context, null); }

    /** Call once, when the Firebase cached account is known and before rendering customer data. */
    public static synchronized void initialize(Context context, String email) {
        if (preferences != null) return;
        app = context.getApplicationContext();
        preferences = app.getSharedPreferences("mobile_telemetry", Context.MODE_PRIVATE);
        String androidId = Settings.Secure.getString(app.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (androidId == null || androidId.isEmpty()) {
            androidId = preferences.getString("installId", null);
            if (androidId == null) {
                androidId = UUID.randomUUID().toString();
                preferences.edit().putString("installId", androidId).commit();
            }
        }
        deviceTag = "device-" + androidId;
        identity = tag(email);
        applyConsent(preferences.getBoolean(CONSENT, true));
    }

    public static boolean available() { return true; }

    public static synchronized boolean enabled() { return sharing; }

    public static synchronized void setEnabled(boolean enabled) {
        if (preferences == null || enabled == sharing) return;
        // Complete this infrequent write before acknowledging a privacy change.
        preferences.edit().putBoolean(CONSENT, enabled).commit();
        applyConsent(enabled);
    }

    private static void applyConsent(boolean enabled) {
        generation++;
        loginEpoch++;
        ProductAnalytics.applyConsent(enabled);
        if (sharing && !enabled) {
            Dynatrace.identifyUser(null);
            Dynatrace.endVisit();
        }
        sharing = false;
        // The root plugin starts OneAgent before this code runs. Safest is the SDK default
        // for Session Replay and covers text, editable fields, images, web views and switches.
        Dynatrace.applyUserPrivacyOptions(UserPrivacyOptions.builder()
                .withDataCollectionLevel(enabled ? DataCollectionLevel.USER_BEHAVIOR : DataCollectionLevel.OFF)
                .withCrashReportingOptedIn(enabled)
                .withScreenRecordOptedIn(enabled)
                .withCrashReplayOptedIn(enabled)
                .build());
        sharing = enabled;
        if (sharing) Dynatrace.identifyUser(identity);
    }

    private static String tag(String email) {
        return email == null || email.trim().isEmpty() ? deviceTag : email.trim();
    }

    public static synchronized void identity(Context context, String email) {
        if (preferences == null) { initialize(context, email); return; }
        String next = tag(email);
        if (next.equals(identity)) return;
        // Firebase can notify its account listener before completing the sign-in task.
        // Only the expected transition from device to account may continue that attempt.
        if (!deviceTag.equals(identity)) loginEpoch++;
        ProductAnalytics.invalidatePending();
        generation++;
        if (sharing) {
            Dynatrace.identifyUser(null);
            Dynatrace.endVisit();
        }
        identity = next;
        if (sharing) Dynatrace.identifyUser(identity);
    }

    public static synchronized void clearSession() {
        loginEpoch++;
        ProductAnalytics.invalidatePending();
        if (app != null) identity(app, null);
    }

    public static synchronized void action(Action action) {
        if (!sharing || action == null) return;
        if (action.view != null) Dynatrace.startView(action.view);
        // OneAgent separately captures the native user action. This semantic event has only
        // bounded business context, never a dynamic button label or an additional user action.
        JSONObject fields = new JSONObject();
        try {
            fields.put("action", action.title);
        } catch (JSONException ignored) { return; }
        Dynatrace.sendBizEvent("salesdrone.android.interaction", fields);
    }

    public static synchronized Login beginLogin() {
        return new Login(sharing ? ++loginEpoch : -1, SystemClock.elapsedRealtime());
    }

    public static final class Login {
        private final long epoch;
        private final long start;
        private boolean finished;
        private Login(long epoch, long start) { this.epoch = epoch; this.start = start; }
        public boolean succeeded(String email) {
            synchronized (Telemetry.class) {
                if (!valid()) return false;
                String authenticated = tag(email);
                if (!identity.equals(deviceTag) && !identity.equals(authenticated)) return false;
                identity(app, email);
                return finish(true);
            }
        }

        public boolean failed() { return finish(false); }

        private boolean valid() { return !finished && sharing && epoch == loginEpoch; }

        private boolean finish(boolean succeeded) {
            synchronized (Telemetry.class) {
                if (!valid()) return false;
                finished = true;
                JSONObject fields = new JSONObject();
                try {
                    fields.put("operation", "auth.sign_in");
                    fields.put("outcome", succeeded ? "success" : "failure");
                    fields.put("duration_ms", SystemClock.elapsedRealtime() - start);
                } catch (JSONException ignored) { return false; }
                if (succeeded) ProductAnalytics.googleLogin();
                Dynatrace.sendBizEvent("salesdrone.android.authentication", fields);
                return true;
            }
        }
    }

    enum Operation {
        NOTIFICATIONS("GET", "/notifications", "notifications.list"),
        NOTIFICATION_READ("PATCH", "/notifications/:id", "notification.update"),
        TASK("GET", "/tasks/:id", "task.read"),
        COMPANIES("GET", "/companies", "companies.list"),
        SESSION("GET", "/me", "session.read"), SEARCH("GET", "/leads", "leads.list"),
        PREFERENCES("PATCH", "/me", "preferences.update"),
        EMAIL_PREFERENCES("GET", "/email/preferences", "email.preferences.read"),
        UPDATE_EMAIL_PREFERENCES("PATCH", "/email/preferences", "email.preferences.update"),
        POLICY("GET", "/workspace-settings", "workspace.policy.read"),
        UPDATE_POLICY("PATCH", "/workspace-settings", "workspace.policy.update"),
        LEAD("GET", "/leads/:id", "lead.read"), HISTORY("GET", "/leads/:id/activities", "lead.history"),
        SCORE("GET", "/leads/:id/score", "lead.score"), LEAD_TASKS("GET", "/leads/:id/tasks", "lead.tasks"), JOURNEY("GET", "/leads/:id/journey", "lead.journey"),
        FILES("GET", "/leads/:id/attachments", "lead.files"),
        ADD_ACTIVITY("POST", "/leads/:id/activities", "lead.activity.add"),
        CREATE_LEAD("POST", "/leads", "lead.create"), EDIT_LEAD("PATCH", "/leads/:id", "lead.update"),
        CREATE_TASK("POST", "/tasks", "task.create"),
        ACCEPT_INVITATION("POST", "/invitations/:id/accept", "invitation.accept"),
        UPDATE_LEAD_TASK("PATCH", "/leads/:id/tasks/:id", "lead.task.update"),
        FIELDS("GET", "/field-options", "field.options"), TASKS("GET", "/tasks", "tasks.list"),
        UPDATE_TASK("PATCH", "/tasks/:id", "task.update");

        final String method;
        final String route;
        final String name;
        final Pattern path;
        Operation(String method, String route, String name) {
            this.method = method;
            this.route = route;
            this.name = name;
            path = Pattern.compile(API_PATH + route.replace(":id", "[^/]+"));
        }
        static Operation match(HttpURLConnection connection) {
            URL url = connection.getURL();
            if (!"https".equalsIgnoreCase(url.getProtocol()) || !API_HOST.equalsIgnoreCase(url.getHost())
                    || url.getUserInfo() != null || (url.getPort() != -1 && url.getPort() != 443)) return null;
            for (Operation op : values()) {
                if (op.method.equals(connection.getRequestMethod()) && op.path.matcher(url.getPath()).matches()) return op;
            }
            return null;
        }
    }

    public static synchronized Request begin(HttpURLConnection connection) {
        if (!sharing) return Request.NONE;
        Operation operation = Operation.match(connection);
        if (operation == null) return Request.NONE;
        TraceContext context = Dynatrace.generateTraceContext(connection.getRequestProperty("traceparent"),
                connection.getRequestProperty("tracestate"));
        if (context != null) {
            connection.setRequestProperty("traceparent", context.getTraceparent());
            if (context.getTracestate() != null) connection.setRequestProperty("tracestate", context.getTracestate());
        }
        return new Request(operation, generation, context == null ? null : context.getTraceparent());
    }

    public static final class Request {
        private static final Request NONE = new Request(null, -1, null);
        private final Operation operation;
        private final long generationAtStart;
        private final String traceparent;
        private final long start = SystemClock.elapsedRealtime();
        private boolean finished;

        private Request(Operation operation, long generationAtStart, String traceparent) {
            this.operation = operation;
            this.generationAtStart = generationAtStart;
            this.traceparent = traceparent;
        }

        public void finish(int status) {
            synchronized (Telemetry.class) {
                if (operation == null || finished || !sharing || generationAtStart != generation) return;
                finished = true;
                ProductAnalytics.apiResponse(operation, status);
                // Only an allowlisted route template is reported. The original path and query stay local.
                String url = "https://" + API_HOST + API_PATH + operation.route;
                HttpRequestEventData event = new HttpRequestEventData(url, operation.method)
                        .withDuration(SystemClock.elapsedRealtime() - start);
                if (status >= 100 && status <= 599) event.withStatusCode(status);
                if (traceparent != null) event.withTraceparentHeader(traceparent);
                Dynatrace.sendHttpRequestEvent(event);

                JSONObject fields = new JSONObject();
                try {
                    fields.put("operation", operation.name);
                    fields.put("event.authority", "client-observed");
                    fields.put("outcome", status == 0 ? "transport_failure" : status >= 200 && status < 300 ? "success" : "http_error");
                    if (status >= 100 && status <= 599) fields.put("http.response.status_code", status);
                    if (traceparent != null) {
                        String[] parts = traceparent.split("-");
                        if (parts.length >= 4 && parts[1].matches("[0-9a-f]{32}")) fields.put("trace_id", parts[1]);
                    }
                } catch (JSONException ignored) {
                    return;
                }
                Dynatrace.sendBizEvent("salesdrone.android.operation.response", fields);
            }
        }
    }
}
