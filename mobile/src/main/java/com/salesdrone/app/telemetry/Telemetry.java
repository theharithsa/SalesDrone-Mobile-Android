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
        DEVICES("GET", "/devices", "devices.list", "notifications"),
        REGISTER_DEVICE("POST", "/devices", "device.register", "notifications"),
        REVOKE_DEVICE("DELETE", "/devices/:id", "device.revoke", "notifications"),
        TEST_DEVICE("POST", "/devices/:id/test", "device.test", "notifications"),
        ASSIGN_TASK("PATCH", "/leads/:id/tasks/:id/assignment", "lead.task.assign", "lead-tools"),
        CORRECT_ACTIVITY("POST", "/activities/:id/corrections", "activity.correct", "lead-tools"),
        CHANGE_REMINDER("PATCH", "/activities/:id/automatic-reminder", "activity.reminder", "lead-tools"),
        ATTACHMENT_CREATE("POST", "/leads/:id/attachments", "lead.file.create", "lead-tools"),
        ATTACHMENT_UPLOAD("PUT", "/leads/:id/attachments/:id/content", "lead.file.upload"),
        ATTACHMENT_DOWNLOAD("GET", "/leads/:id/attachments/:id/content", "lead.file.download"),
        ATTACHMENT_DELETE("DELETE", "/leads/:id/attachments/:id", "lead.file.delete", "lead-tools"),
        REFRESH_SCORE("POST", "/leads/:id/score/refresh", "lead.score.refresh", "lead-tools"),
        ASSIGN_LEAD("PATCH", "/leads/:id/assignment", "lead.assign", "lead-tools"),
        ARCHIVE_LEAD("POST", "/leads/:id/archive", "lead.archive", "lead-tools"),
        WORKSHEET_SCORES("GET", "/lead-scores", "lead.scores", "worksheet"),
        WORKSHEET_ASSIGNEES("GET", "/lead-assignees", "lead.assignees", "worksheet lead-tools"),
        WORKSHEET_EXPORT("POST", "/leads/export", "lead.export", "worksheet"),
        WORKSHEET_PREVIEW("POST", "/leads/batch/preview", "lead.batch.preview", "worksheet"),
        WORKSHEET_BATCH("POST", "/leads/batch", "lead.batch.update", "worksheet"),
        DEVELOPER_TOKENS("GET", "/personal-access-tokens", "tokens.list", "developer"),
        DEVELOPER_CREATE("POST", "/personal-access-tokens", "tokens.create", "developer"),
        DEVELOPER_REVOKE("DELETE", "/personal-access-tokens/:id", "tokens.revoke", "developer"),
        TEAM_REPORT("GET", "/team", "team.report", "team"),
        TEAM_ACTIVITIES("GET", "/team/members/:id/activities", "team.activities", "team"),
        DASHBOARD_READ("GET", "/dashboard", "dashboard.read", "dashboard"),
        DASHBOARD_INSIGHTS("POST", "/dashboard/insights", "dashboard.insights", "dashboard"),
        HYGIENE_HISTORY("GET", "/lead-hygiene/scans", "hygiene.history", "hygiene"),
        HYGIENE_RUN("POST", "/lead-hygiene/scans", "hygiene.run", "hygiene"),
        HYGIENE_REPORT("GET", "/lead-hygiene/scans/:id", "hygiene.report", "hygiene"),
        HYGIENE_FINDINGS("GET", "/lead-hygiene/scans/:id/findings", "hygiene.findings", "hygiene"),
        HYGIENE_LEADS("GET", "/lead-hygiene/scans/:id/findings/:id/leads", "hygiene.leads", "hygiene"),
        HYGIENE_DELETE("DELETE", "/lead-hygiene/scans/:id", "hygiene.delete", "hygiene"),
        HYGIENE_SUMMARY("POST", "/lead-hygiene/scans/:id/summary", "hygiene.summary", "hygiene"),
        ASSISTANT_START("POST", "/lead-assistant/conversations", "assistant.start", "assistant"),
        ASSISTANT_HISTORY("GET", "/lead-assistant/conversations", "assistant.history", "assistant"),
        ASSISTANT_MESSAGES("GET", "/lead-assistant/conversations/:id/messages", "assistant.messages", "assistant"),
        ASSISTANT_ASK("POST", "/lead-assistant/conversations/:id/questions", "assistant.ask", "assistant"),
        ASSISTANT_RESULTS("GET", "/lead-assistant/requests/:id/leads", "assistant.results", "assistant"),
        ASSISTANT_CANCEL("POST", "/lead-assistant/requests/:id/cancel", "assistant.cancel", "assistant"),
        ASSISTANT_DELETE("DELETE", "/lead-assistant/conversations/:id", "assistant.delete", "assistant"),
        EMAIL_THREADS("GET", "/email/threads", "email.threads", "email"),
        EMAIL_THREAD("GET", "/email/threads/:id", "email.thread", "email"),
        EMAIL_READ("PATCH", "/email/threads/:id/read", "email.read", "email"),
        EMAIL_COMPOSE("POST", "/email/threads", "email.compose", "email"),
        EMAIL_REPLY("POST", "/email/threads/:id/replies", "email.reply", "email"),
        EMAIL_MATCH("GET", "/email/threads/:id/match", "email.match", "email"),
        EMAIL_LINK("PATCH", "/email/threads/:id/lead", "email.link", "email"),
        EMAIL_DELETE("DELETE", "/email/threads/:id", "email.delete", "email"),
        IMPORT_LIST("GET", "/imports", "import.list", "imports"),
        IMPORT_JOB("GET", "/imports/:id", "import.job", "imports"),
        IMPORT_ROWS("GET", "/imports/:id/rows", "import.rows", "imports"),
        IMPORT_REPORT("GET", "/imports/:id/report", "import.report", "imports"),
        IMPORT_PREVIEW("POST", "/imports/preview", "import.preview", "imports"),
        IMPORT_PLAN("POST", "/imports/:id/plan", "import.plan", "imports"),
        IMPORT_REVIEW("POST", "/imports/:id/review", "import.review", "imports"),
        IMPORT_DECIDE("PATCH", "/imports/:id/rows/:id", "import.decide", "imports"),
        IMPORT_REFRESH("POST", "/imports/:id/refresh", "import.refresh", "imports"),
        IMPORT_COMMIT("POST", "/imports/:id/commit", "import.commit", "imports"),
        IMPORT_DELETE("DELETE", "/imports/:id", "import.delete", "imports"),
        FIELDS_UPDATE("PATCH", "/field-options", "fields.update", "fields field-order lead-header choices imports"),
        ARCHIVES_LIST("GET", "/archived-leads", "archives.list", "archives"),
        LEAD_RESTORE("POST", "/leads/:id/restore", "lead.restore", "archives"),
        INSIGHTS_SETTINGS("GET", "/ai-settings", "insights.settings", "ai"),
        INSIGHTS_SETTINGS_UPDATE("PATCH", "/ai-settings", "insights.settings.update", "ai"),
        SCORING_SETTINGS("GET", "/scoring-settings", "scoring.settings", "scoring"),
        SCORING_SETTINGS_UPDATE("PATCH", "/scoring-settings", "scoring.settings.update", "scoring"),
        RESEARCH_SETTINGS("GET", "/lead-research-settings", "research.settings", "research"),
        RESEARCH_SETTINGS_UPDATE("PATCH", "/lead-research-settings", "research.settings.update", "research"),
        ASSISTANT_INDEX("GET", "/lead-assistant/index", "assistant.index", "research"),
        ASSISTANT_REBUILD("POST", "/lead-assistant/index", "assistant.rebuild", "research"),
        PEOPLE_MEMBERS("GET", "/members", "people.members", "access email-workspace worksheet lead-tools"),
        PEOPLE_UPDATE("PATCH", "/members/:id", "people.update", "access"),
        PEOPLE_INVITATIONS("GET", "/invitations", "people.invitations", "access"),
        PEOPLE_INVITE("POST", "/invitations", "people.invite", "access"),
        PEOPLE_REVOKE("DELETE", "/invitations/:id", "people.revoke", "access"),
        PEOPLE_RESEND("POST", "/email/invitations/:id/resend", "people.resend", "access"),
        LEAD_RESET_STATUS("GET", "/lead-data-reset", "lead.reset.status", "data"),
        LEAD_RESET_PREVIEW("POST", "/lead-data-reset/preview", "lead.reset.preview", "data"),
        LEAD_RESET_START("POST", "/lead-data-reset", "lead.reset.start", "data"),
        LEAD_RESET_RESUME("POST", "/lead-data-reset/:id/resume", "lead.reset.resume", "data"),
        EMAIL_SETTINGS("GET", "/email/settings", "email.settings", "email-workspace"),
        EMAIL_SETTINGS_UPDATE("PATCH", "/email/settings", "email.settings.update", "email-workspace"),
        EMAIL_BETA("GET", "/email/beta/settings", "email.beta", "email-workspace"),
        EMAIL_BETA_UPDATE("PATCH", "/email/beta/settings", "email.beta.update", "email-workspace"),
        EMAIL_PREVIEW("POST", "/email/preview", "email.preview", "email-workspace"),
        EMAIL_TEST("POST", "/email/test", "email.test", "email-workspace"),
        EMAIL_DELIVERIES("GET", "/email/deliveries", "email.deliveries", "email-workspace"),
        NOTIFICATIONS("GET", "/notifications", "notifications.list"),
        NOTIFICATION_READ("PATCH", "/notifications/:id", "notification.update"),
        DELETE_TASK("DELETE", "/tasks/:id", "task.delete"),
        TASK("GET", "/tasks/:id", "task.read"),
        COMPANIES("GET", "/companies", "companies.list"),
        SESSION("GET", "/me", "session.read"), SEARCH("GET", "/leads", "leads.list", "team dashboard email worksheet"),
        PREFERENCES("PATCH", "/me", "preferences.update", "dashboard"),
        EMAIL_PREFERENCES("GET", "/email/preferences", "email.preferences.read"),
        UPDATE_EMAIL_PREFERENCES("PATCH", "/email/preferences", "email.preferences.update"),
        POLICY("GET", "/workspace-settings", "workspace.policy.read", "email-workspace"),
        UPDATE_POLICY("PATCH", "/workspace-settings", "workspace.policy.update"),
        LEAD("GET", "/leads/:id", "lead.read", "lead-tools"), HISTORY("GET", "/leads/:id/activities", "lead.history", "lead-tools"),
        SCORE("GET", "/leads/:id/score", "lead.score", "lead-tools"), LEAD_TASKS("GET", "/leads/:id/tasks", "lead.tasks", "lead-tools"), JOURNEY("GET", "/leads/:id/journey", "lead.journey"),
        FILES("GET", "/leads/:id/attachments", "lead.files", "lead-tools"),
        ADD_ACTIVITY("POST", "/leads/:id/activities", "lead.activity.add"),
        CREATE_LEAD("POST", "/leads", "lead.create"), EDIT_LEAD("PATCH", "/leads/:id", "lead.update", "lead-tools"),
        CREATE_TASK("POST", "/tasks", "task.create"),
        ACCEPT_INVITATION("POST", "/invitations/:id/accept", "invitation.accept"),
        UPDATE_LEAD_TASK("PATCH", "/leads/:id/tasks/:id", "lead.task.update"),
        FIELDS("GET", "/field-options", "field.options", "imports fields field-order lead-header choices research dashboard"), TASKS("GET", "/tasks", "tasks.list"),
        UPDATE_TASK("PATCH", "/tasks/:id", "task.update");

        final String method;
        final String route;
        final String name;
        final Pattern path;
        final java.util.List<String> tools;
        Operation(String method, String route, String name) { this(method, route, name, ""); }
        Operation(String method, String route, String name, String tools) {
            this.tools = java.util.Arrays.asList(tools.split(" "));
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

    public static boolean permits(String tool, String method, String path) {
        if (!path.matches("/[a-zA-Z0-9_.:/-]+")) return false;
        for (Operation operation : Operation.values()) {
            if (operation.tools.contains(tool) && operation.method.equals(method)
                    && operation.path.matcher(API_PATH + path).matches()) return true;
        }
        return false;
    }

    public static synchronized void workspaceView(String title) {
        if (sharing) Dynatrace.startView(title);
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
