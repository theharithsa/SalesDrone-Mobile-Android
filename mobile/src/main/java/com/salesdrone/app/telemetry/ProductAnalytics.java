package com.salesdrone.app.telemetry;

import android.content.Context;
import android.os.Bundle;

import com.google.firebase.FirebaseApp;
import com.google.firebase.analytics.FirebaseAnalytics;
import com.google.firebase.analytics.FirebaseAnalytics.ConsentStatus;
import com.google.firebase.analytics.FirebaseAnalytics.ConsentType;

import java.util.EnumMap;
import java.util.Locale;
import java.util.function.BiConsumer;

/** GA4 events use only fixed product vocabulary. Customer records and rep identity stay out of parameters. */
public final class ProductAnalytics {
    public enum Screen {
        COMPANIES, COMPANY_LEADS, SETTINGS_PROFILE, SETTINGS_APPEARANCE, SETTINGS_REMINDERS, SETTINGS_EMAIL,
        SETTINGS_POLICY, SETTINGS_WEB, SETTINGS_ABOUT,
        SIGN_IN, INVITATION, TODAY, LEADS, REVIEW, TASKS, LEAD_DETAIL, WORKSPACE, LEAD_CREATE, LEAD_EDIT,
        TASK_CREATE, TASK_EDIT, TASK_COMPLETE, TASK_REOPEN, CALL_REVIEW, COMMENT_REVIEW, SHARED_MESSAGE_REVIEW,
        NOTIFICATIONS, LEAD_PICKER, WORKSPACE_TOOLS, LEAD_TOOLS, WORKSHEET, DEVICES, DEVELOPER, DASHBOARD, TEAM, HYGIENE, ASSISTANT, EMAIL, IMPORTS, ARCHIVES,
        FIELDS, FIELD_ORDER, LEAD_HEADER, CHOICES, AI, SCORING, RESEARCH, ACCESS, DATA, EMAIL_WORKSPACE
    }

    public static void workspaceScreen(com.salesdrone.app.data.WorkspaceTool tool, boolean demo) {
        Screen screen = tool == com.salesdrone.app.data.WorkspaceTool.DEVICES ? Screen.DEVICES
                : Screen.valueOf(tool.slug.replace('-', '_').toUpperCase(Locale.ROOT));
        events.screen(screen, demo, "WorkspaceToolActivity");
    }

    public enum Event {
        LEAD_CREATED, LEAD_UPDATED, COMMENT_SAVED, CALL_LOGGED, TASK_CREATED, TASK_UPDATED, TASK_DELETED, TASK_COMPLETED, TASK_REOPENED,
        LEAD_SEARCHED, DIALER_OPENED, SHARED_MESSAGE_REVIEWED, DEMO_STARTED
    }

    private static FirebaseAnalytics sdk;
    private static final Events events = new Events((name, params) -> sdk.logEvent(name, params));
    public static void reviewWorkspace(boolean active) { events.reviewWorkspace(active); }

    private ProductAnalytics() {}

    public static void initialize(Context context) {
        if (FirebaseApp.initializeApp(context) != null) sdk = FirebaseAnalytics.getInstance(context);
    }

    static void applyConsent(boolean allowed) {
        synchronized (events) {
            events.allow(allowed && sdk != null);
            if (sdk == null) return;
            EnumMap<ConsentType, ConsentStatus> consent = new EnumMap<>(ConsentType.class);
            consent.put(ConsentType.ANALYTICS_STORAGE, allowed ? ConsentStatus.GRANTED : ConsentStatus.DENIED);
            consent.put(ConsentType.AD_STORAGE, ConsentStatus.DENIED);
            consent.put(ConsentType.AD_USER_DATA, ConsentStatus.DENIED);
            consent.put(ConsentType.AD_PERSONALIZATION, ConsentStatus.DENIED);
            sdk.setConsent(consent);
            sdk.setAnalyticsCollectionEnabled(allowed);
        }
    }

    static void invalidatePending() { events.invalidatePending(); }

    public static void screen(Screen screen, boolean demo) { events.screen(screen, demo); }

    public static void event(Event event, boolean demo) { events.record(event, demo); }

    public static Completion begin(Event event, boolean demo) { return events.begin(event, demo); }

    static void googleLogin() { events.googleLogin(); }

    static void apiResponse(Telemetry.Operation operation, int status) { events.apiResponse(operation, status); }

    /** A write counts once its originating callback confirms success within the same collection and account. */
    public static final class Completion {
        private final Events owner;
        private final long epoch;
        private final Event event;
        private final boolean demo;
        private boolean finished;

        private Completion(Events owner, long epoch, Event event, boolean demo) {
            this.owner = owner;
            this.epoch = epoch;
            this.event = event;
            this.demo = demo;
        }

        public void success() {
            synchronized (owner) {
                if (finished || !owner.allowed || epoch != owner.epoch) return;
                finished = true;
                owner.record(event, demo);
            }
        }
    }

    static final class Events {
        private final BiConsumer<String, Bundle> send;
        private boolean allowed;
        private boolean reviewing;
        private long epoch;

        Events(BiConsumer<String, Bundle> send) { this.send = send; }

        synchronized void allow(boolean allow) {
            if (allowed != allow) epoch++;
            allowed = allow;
        }

        synchronized void invalidatePending() { epoch++; }

        synchronized void reviewWorkspace(boolean active) {
            if (reviewing != active) epoch++;
            reviewing = active;
        }

        synchronized Completion begin(Event event, boolean demo) {
            return new Completion(this, allowed ? epoch : -1, event, demo);
        }

        synchronized void record(Event event, boolean demo) {
            if (allowed) send.accept(event.name().toLowerCase(Locale.ROOT), workspaceParameters(demo));
        }

        synchronized void screen(Screen screen, boolean demo) { screen(screen, demo, "MainActivity"); }
        synchronized void screen(Screen screen, boolean demo, String screenClass) {
            if (!allowed) return;
            Bundle params = workspaceParameters(demo);
            params.putString(FirebaseAnalytics.Param.SCREEN_NAME, screen.name().toLowerCase(Locale.ROOT));
            params.putString(FirebaseAnalytics.Param.SCREEN_CLASS, screenClass);
            send.accept(FirebaseAnalytics.Event.SCREEN_VIEW, params);
        }

        synchronized void googleLogin() {
            if (!allowed) return;
            Bundle params = parameters("live");
            params.putString(FirebaseAnalytics.Param.METHOD, "google");
            send.accept(FirebaseAnalytics.Event.LOGIN, params);
        }

        synchronized void apiResponse(Telemetry.Operation operation, int status) {
            if (!allowed) return;
            Bundle params = parameters("live");
            params.putString("crm_operation", operation.name);
            String responseClass = status >= 100 && status < 600 ? (status / 100) + "xx" : "transport_failure";
            params.putString("response_class", responseClass);
            send.accept("crm_api_response", params);
        }

        private Bundle workspaceParameters(boolean demo) {
            return parameters(reviewing ? "review" : demo ? "demo" : "live");
        }

        private static Bundle parameters(String workspace) {
            Bundle params = new Bundle();
            params.putString("workspace_mode", workspace);
            return params;
        }
    }
}
