package com.salesdrone.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import com.salesdrone.app.R;
import com.salesdrone.app.data.ApiError;
import com.salesdrone.app.data.LeadCreateInput;
import com.salesdrone.app.data.Result;
import com.salesdrone.app.data.WorkspaceApi;
import com.salesdrone.app.data.WorkspaceTool;
import com.salesdrone.app.telemetry.ProductAnalytics;
import com.salesdrone.app.telemetry.ProductAnalytics.Event;
import com.salesdrone.app.telemetry.ProductAnalytics.Screen;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.json.*;

public final class SalesUi {
    public interface Host {
        boolean configured();
        boolean isDemo();
        boolean isReview();
        void startReview(Result<JSONObject> callback);
        void resetReview(Runnable done);
        WorkspaceApi workspaceApi();
        void loadProfilePhoto(JSONObject identity, Consumer<android.graphics.Bitmap> display);
        void restore(Result<JSONObject> callback);
        default void revalidate(Result<JSONObject> callback) { restore(callback); }
        void signIn(Result<JSONObject> callback);
        void acceptInvitation(String id, Result<JSONObject> callback);
        void startDemo(Result<JSONObject> callback);
        void signOut();
        void appearance(boolean dark);
        boolean diagnosticsAvailable();
        boolean diagnosticsEnabled();
        void diagnostics(boolean enabled);
        void action(String action);
        void openTool(WorkspaceTool tool, boolean dark);
        void openMail(String section, String record, boolean dark);
        void openLeadTool(String lead, String section, boolean dark);
        void dial(String phone, String leadId);
        boolean enterpriseCalls();
        void importCall(String leadId, String phone);
    }

    private enum Route { SIGN, ROOT, TOOLS, INBOX, COMPANIES, COMPANY_LEADS, DETAIL, FORM, PICK, WORKSPACE, LEAD_EDIT, TASK_EDIT }
    private static final String[] TABS = {"Today", "Leads", "Review", "Tasks", "Emails"};
    // Keep the original saved-state values for Review and Tasks. Review is now reached from Today.
    private static final int REVIEW = 2, MAIL = 4;
    private final Page mail = new Page();
    private int folder;
    private String mailQuery = "", stageFilter = "";
    private boolean todayOnly = true, expandedInsights;
    private static final long DASHBOARD_FRESH_MS = Duration.ofMinutes(5).toMillis();
    private static final long CHECK_MS = Duration.ofMinutes(1).toMillis();
    private long seenVersion, checkedAt, refreshedAt;
    private boolean checking;
    private int fieldsStamp;
    private final Runnable check = this::checkWorkspace;
    private final java.util.function.LongSupplier clock;
    private final Activity activity;
    private final Host host;
    private final Widgets w;
    private final NativeShell shell;
    private ActionSheet editor;
    private final WelcomeScreen welcome;
    private final WorkspaceSettings workspaceSettings;
    private final SharedPreferences writes;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final int[] offsets = new int[TABS.length];
    private final Page inbox = new Page(), companies = new Page(), companyMembers = new Page();
    private String companyQuery = "", selectedCompany = "";
    private boolean pendingInbox, restoring;
    private Route detailReturn = Route.ROOT;
    private boolean updatingNotification;
    private Screen lastReportedScreen;
    private Route drawnRoute;
    private int drawnTab, drawnDepth;
    private String drawnSettings = "";
    private boolean foreground, lastScreenWasDemo;
    private Route route = Route.SIGN, workspaceReturn = Route.ROOT, formReturn = Route.ROOT;
    private JSONObject profile, lead, fields, invitation;
    private AccountAvatar avatar;
    private WorkspaceInsights dashboard;
    private int dashboardStamp;
    private long dashboardLoadedAt;
    private ZoneId dashboardZone;
    private boolean dashboardLoading;
    private String dashboardError = "";
    private String leadId = "", query = "", find = "", searchField = "name", error = "", shared = "";
    private int tab, epoch, detailStamp;
    private boolean busy, started, fieldsLoading, detailLoading, taskCompleted;
    private Draft draft;
    private final Page leads = new Page(), tasks = new Page(), timeline = new Page(), choices = new Page();

    private enum LeadPanel {
        INFO("Details", null), ACTIVITY("Activity", WorkspaceApi.LeadCollection.ACTIVITY),
        TASKS("Tasks", WorkspaceApi.LeadCollection.TASKS), JOURNEY("Journey", WorkspaceApi.LeadCollection.JOURNEY),
        FILES("Files", WorkspaceApi.LeadCollection.FILES), SCORE("Score", null);
        final String label;
        final WorkspaceApi.LeadCollection collection;
        LeadPanel(String label, WorkspaceApi.LeadCollection collection) { this.label = label; this.collection = collection; }
    }
    private LeadPanel leadPanel = LeadPanel.INFO;
    private final EnumMap<LeadPanel, Page> leadPages = new EnumMap<>(LeadPanel.class);
    private String activityFilter = "All", scoreError = "";
    private JSONObject score;
    private boolean scoreLoading;

    private static final class Page {
        final ArrayList<JSONObject> items = new ArrayList<>();
        boolean loaded, loading, historyComplete;
        String next = "", error = "";
        int stamp, errorStatus;
        void reset() {
            stamp++;
            items.clear();
            loaded = loading = historyComplete = false;
            next = error = "";
            errorStatus = 0;
        }
    }
    private static final class Draft {
        String kind, notes = "", outcome = "", leadId = "", leadName = "", avatarId = "", message = "", key = "",
                     sourceText = "";
        int version, duration = -1;
        boolean sourceShared, locked, stale;
        JSONObject sent;
        Draft(String type) {
            kind = type;
        }
    }

    public SalesUi(Activity activity, Host host) {
        this(activity, host, SystemClock::elapsedRealtime);
    }

    SalesUi(Activity activity, Host host, java.util.function.LongSupplier clock) {
        this.clock = clock;
        this.activity = activity;
        this.host = host;
        w = new Widgets(activity);
        shell = new NativeShell(w, this::selectNavigation);
        welcome = new WelcomeScreen(w);
        SharedPreferences settings = activity.getSharedPreferences("native-appearance", Activity.MODE_PRIVATE);
        writes = activity.getSharedPreferences("native-pending-review", Activity.MODE_PRIVATE);
        workspaceSettings = new WorkspaceSettings(w, host, () -> {
            if (route == Route.WORKSPACE) draw();
        }, this::signOut, this::diagnosticsControl, settings);
    }
    public void start() {
        started = true;
        restoring = true;
        authenticate(host::restore);
    }
    public void setForeground(boolean value) {
        foreground = value;
        main.removeCallbacks(check);
        if (foreground) {
            checkWorkspace();
            if (!checking) loadDashboardIfNeeded();
            reportVisibleScreen();
        }
    }

    private boolean liveWorkspace() {
        return profile != null && !host.isDemo() && !host.isReview();
    }

    private void scheduleCheck() {
        main.removeCallbacks(check);
        if (foreground && liveWorkspace() && !checking)
            main.postDelayed(check, Math.max(0, checkInterval() - (clock.getAsLong() - checkedAt)));
    }

    private long checkInterval() {
        return s(profile, "workspaceRevision").isEmpty() ? DASHBOARD_FRESH_MS : CHECK_MS;
    }

    /** Check membership and the small change token only while the main activity is visible. */
    private void checkWorkspace() {
        if (!foreground || !liveWorkspace() || checking) return;
        if (clock.getAsLong() - checkedAt < checkInterval()) {
            refreshVisible();
            scheduleCheck();
            return;
        }
        checking = true;
        host.revalidate(result(next -> {
            checking = false;
            checkedAt = clock.getAsLong();
            if (next == null || !api().sameAccess(profile)) {
                signOut(false);
                toast("Workspace access changed. Sign in again to continue.");
                return;
            }
            profile = next;
            // Time-based totals and maintenance outside API transactions still need a bounded refresh.
            if (checkedAt - refreshedAt >= DASHBOARD_FRESH_MS) api().invalidateReads();
            refreshVisible();
            scheduleCheck();
        }, failure -> {
            checking = false;
            checkedAt = clock.getAsLong();
            if (failure.status == 401 || failure.status == 403) {
                signOut(false);
                toast(message(failure));
                return;
            }
            scheduleCheck();
        }));
    }

    private boolean canRefresh() {
        return !busy && (route == Route.ROOT || route == Route.COMPANIES
                || route == Route.COMPANY_LEADS || route == Route.DETAIL);
    }

    private void refreshVisible() {
        if (!foreground || !canRefresh() || seenVersion == api().dataVersion()) return;
        rememberOffset();
        resetWorkspaceReads();
        if (route == Route.DETAIL) openLead(leadId, leadPanel);
        else enter();
    }

    private void resetWorkspaceReads() {
        seenVersion = api().dataVersion();
        refreshedAt = clock.getAsLong();
        resetLeadLists();
        fieldsStamp++;
        fieldsLoading = false;
        fields = null;
        if (cap("leads:read")) fetchFields();
    }
    public void saveState(Bundle b) {
        b.putInt("sales-tab", tab);
        rememberOffset();
        b.putIntArray("sales-scroll", offsets);
    }
    public void restoreState(Bundle b) {
        tab = Math.max(0, Math.min(TABS.length - 1, b.getInt("sales-tab", 0)));
        int[] a = b.getIntArray("sales-scroll");
        if (a != null && a.length <= offsets.length)
            System.arraycopy(a, 0, offsets, 0, a.length);
    }
    public void onConfigurationChanged() {
        if (started) {
            rememberOffset();
            draw();
        }
    }
    private void rememberOffset() {
        if (route == Route.ROOT && shell.scroll != null)
            offsets[tab] = shell.scroll.getScrollY();
    }
    private WorkspaceApi api() {
        return host.workspaceApi();
    }
    private static String s(JSONObject o, String k) {
        return o == null || o.isNull(k) ? "" : o.optString(k, "");
    }
    private static JSONObject obj(Object... pairs) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i < pairs.length; i += 2) o.put((String) pairs[i], pairs[i + 1]);
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
        return o;
    }
    private static String join(String... parts) {
        ArrayList<String> a = new ArrayList<>();
        for (String v : parts)
            if (v != null && !v.isEmpty())
                a.add(v);
        return String.join(" · ", a);
    }
    private String scope() {
        return (host.isReview() ? "review/" : host.isDemo() ? "sample/" : "live/")
                + s(profile == null ? null : profile.optJSONObject("identity"), "uid");
    }
    private boolean cap(String name) {
        JSONObject member = profile == null ? null : profile.optJSONObject("member");
        JSONArray caps = member == null ? null : member.optJSONArray("capabilities");
        if (caps != null && member.optBoolean("active"))
            for (int i = 0; i < caps.length(); i++)
                if (name.equals(caps.optString(i)))
                    return true;
        return false;
    }
    private ZoneId displayZone() {
        JSONObject preferences = profile == null ? null : profile.optJSONObject("preferences");
        try {
            return ZoneId.of(s(preferences, "timezone"));
        } catch (DateTimeException ignored) {
            return ZoneId.systemDefault();
        }
    }

    private String date(String raw, boolean time) {
        if (raw.isEmpty())
            return "";
        try {
            ZonedDateTime z = OffsetDateTime.parse(raw).atZoneSameInstant(displayZone());
            return z.format(DateTimeFormatter.ofPattern(
                    time ? "MMM d · h:mm a" : "EEE, MMM d", Locale.getDefault()));
        } catch (java.time.DateTimeException e) {
            return raw;
        }
    }
    private boolean alive(int e) {
        return e == epoch && !activity.isFinishing() && !activity.isDestroyed();
    }
    private Result<JSONObject> result(Consumer<JSONObject> ok, Consumer<ApiError> fail) {
        int e = epoch;
        return new Result<>() {
            public void success(JSONObject value) {
                main.post(() -> {
                    if (alive(e))
                        ok.accept(value);
                });
            }
            public void failure(ApiError ex) {
                main.post(() -> {
                    if (alive(e))
                        fail.accept(ex);
                });
            }
        };
    }
    private String message(ApiError ex) {
        return ex.getMessage() == null ? "The request could not be completed." : ex.getMessage();
    }
    private void authenticate(Consumer<Result<JSONObject>> method) {
        busy = true;
        error = "";
        route = Route.SIGN;
        draw();
        method.accept(result(
                p
                -> {
                    busy = false;
                    restoring = false;
                    if (p == null) {
                        route = Route.SIGN;
                        draw();
                        return;
                    }
                    JSONObject member = p.optJSONObject("member");
                    if (member == null || !member.optBoolean("active")) {
                        invitation = p.optJSONObject("invitation");
                        if (invitation != null && !s(invitation, "id").isEmpty()) {
                            route = Route.SIGN;
                            draw();
                            return;
                        }
                        host.signOut();
                        error = "This account needs an active SalesDrone workspace membership.";
                        draw();
                        return;
                    }
                    profile = p;
                    seenVersion = api().dataVersion();
                    checkedAt = refreshedAt = clock.getAsLong();
                    scheduleCheck();
                    JSONObject identity = p.optJSONObject("identity");
                    avatar = new AccountAvatar(s(identity, "name"));
                    host.loadProfilePhoto(identity, avatar::setPhoto);
                    if (cap("leads:read")) fetchFields();
                    invitation = null;
                    route = Route.ROOT;
                    if (!shared.isEmpty())
                        tab = 2;
                    host.action("OPEN_" + TABS[tab].toUpperCase(Locale.ROOT));
                    restorePending();
                    if (pendingInbox && route == Route.ROOT && !busy && draft == null && shared.isEmpty()) openReminderInbox();
                    else enter();
                },
                ex -> {
                    busy = false;
                    restoring = false;
                    error = message(ex);
                    draw();
                }));
    }
    private void signOut() {
        signOut(true);
    }
    private void signOut(boolean clearReceipt) {
        main.removeCallbacks(check);
        checking = false;
        welcome.reset();
        inbox.reset();
        detailReturn = Route.ROOT;
        epoch++;
        if (clearReceipt) writes.edit().remove(scope()).apply();
        host.signOut();
        workspaceSettings.reset();
        companies.reset();
        companyMembers.reset();
        companyQuery = selectedCompany = "";
        profile = lead = fields = invitation = null;
        avatar = null;
        invalidateDashboard();
        editLead = editTask = taskLead = null;
        pickingTaskLead = false;
        taskTitle = taskNote = "";
        leadDraft.clear();
        customDraft = new JSONObject();
        score = null;
        scoreError = "";
        leadPages.clear();
        draft = null;
        mail.reset();
        folder = 0;
        mailQuery = stageFilter = "";
        todayOnly = true;
        expandedInsights = false;
        shared = query = find = leadId = error = "";
        Arrays.fill(offsets, 0);
        tab = 0;
        busy = detailLoading = fieldsLoading = false;
        taskCompleted = false;
        for (Page p : new Page[] {leads, tasks, timeline, choices}) p.reset();
        route = Route.SIGN;
        draw();
    }
    private void enter() {
        if (liveWorkspace() && canRefresh() && seenVersion != api().dataVersion()) resetWorkspaceReads();
        draw();
        if (route == Route.COMPANIES || route == Route.COMPANY_LEADS) {
            Page page = route == Route.COMPANIES ? companies : companyMembers;
            if (fields == null) fetchFields();
            else if (!page.loaded && !page.loading) loadCompanyPage(false);
        }
        if (route == Route.ROOT) {
            loadDashboardIfNeeded();
            if (tab == MAIL && canMail() && !mail.loaded) loadMail(false);
            if ((tab == 0 || tab == 3) && !tasks.loaded)
                loadTasks(false);
            if ((tab == 0 || tab == 1) && !leads.loaded && cap("leads:read"))
                loadLeads(false, false);
        }
    }
    private void selectNavigation(int index) {
        if (index == 4) {
            if (route == Route.WORKSPACE) workspaceSettings.leave(workspaceSettings::home);
            else openSettings(false);
        } else selectTab(index == 2 ? MAIL : index);
    }

    private void openSettings(boolean profilePage) {
        if (busy) return;
        rememberOffset();
        workspaceSettings.reset();
        workspaceReturn = route;
        route = Route.WORKSPACE;
        host.action("OPEN_WORKSPACE");
        draw();
        if (profilePage) workspaceSettings.profile();
    }

    private void selectTab(int index) {
        if (busy) {
            toast("Finishing the current request.");
            return;
        }
        if (route == Route.WORKSPACE) {
            workspaceSettings.leave(() -> {
                workspaceSettings.reset();
                showTab(index);
            });
            return;
        }
        showTab(index);
    }
    private void showTab(int index) {
        if (index == tab && route == Route.ROOT) {
            shell.scroll.scrollTo(0, 0);
            offsets[tab] = 0;
            return;
        }
        rememberOffset();
        tab = index;
        route = Route.ROOT;
        error = "";
        host.action("OPEN_" + TABS[tab].toUpperCase(Locale.ROOT));
        enter();
    }
    public boolean back() {
        if (busy && route != Route.SIGN) {
            toast("Finishing the current request.");
            return true;
        }
        switch (route) {
            case PICK:
                route = pickingTaskLead ? Route.TASK_EDIT : Route.FORM;
                pickingTaskLead = false;
                draw();
                return true;
            case FORM:
                if (draft != null && (!draft.notes.trim().isEmpty() || !draft.outcome.isEmpty())
                        && !draft.locked) {
                    new AlertDialog.Builder(activity)
                            .setTitle("Leave this draft?")
                            .setMessage("Your unsaved edits will be discarded.")
                            .setNegativeButton("Keep editing", null)
                            .setPositiveButton("Discard", (d, b) -> leaveForm())
                            .show();
                } else
                    leaveForm();
                return true;
            case LEAD_EDIT:
            case TASK_EDIT:
                route = editorHome;
                enter();
                return true;
            case COMPANY_LEADS:
                route = Route.COMPANIES;
                enter();
                return true;
            case TOOLS:
            case COMPANIES:
            case INBOX:
                route = Route.ROOT;
                enter();
                return true;
            case DETAIL:
                route = detailReturn;
                enter();
                return true;
            case WORKSPACE:
                return workspaceSettings.leave(() -> {
                    if (workspaceDepth() > 0) workspaceSettings.home();
                    else {
                        workspaceSettings.reset();
                        route = workspaceReturn;
                        enter();
                    }
                });
            case ROOT:
                if (tab != 0) {
                    selectTab(0);
                    return true;
                }
                return false;
            default:
                return false;
        }
    }
    private void leaveForm() {
        draft = null;
        route = formReturn;
        enter();
    }
    public void receiveSharedText(String value) {
        if (value == null || value.trim().isEmpty() || value.length() > 4000)
            return;
        if (!shared.isEmpty() || draft != null) {
            if (!started || profile == null || busy) {
                toast("Finish the current review before sharing another message.");
                return;
            }
            new AlertDialog.Builder(activity)
                    .setTitle("Replace the current shared message?")
                    .setNegativeButton("Keep current", null)
                    .setPositiveButton("Replace", (d, b) -> acceptShare(value))
                    .show();
        } else
            acceptShare(value);
    }
    private void acceptShare(String value) {
        shared = value;
        if (profile != null) {
            draft = null;
            selectTab(2);
            draw();
        }
    }
    public void resumeCall(String id) {
        reviewCall(id, -1, "", System.currentTimeMillis());
    }
    public void reviewCall(String id, int seconds, String direction, long occurred) {
        if (profile == null || !cap("activities:write") || id == null || id.isEmpty())
            return;
        boolean historical = Instant.ofEpochMilli(occurred)
                                     .atZone(ZoneId.systemDefault())
                                     .toLocalDate()
                                     .isBefore(LocalDate.now());
        Draft next = new Draft(historical ? "note" : "call");
        if (seconds >= 0) {
            next.duration = Math.min(86400, seconds);
            next.notes = join(
                    direction, date(Instant.ofEpochMilli(occurred).toString(), true), seconds + " sec");
        }
        launchDraft(next, id, Route.DETAIL);
    }

    private int destinationDepth(Route destination) {
        return switch (destination) {
            case SIGN, ROOT -> 0;
            case COMPANY_LEADS -> 2;
            case DETAIL -> 1 + (detailReturn == Route.COMPANY_LEADS ? 2 : (detailReturn == Route.INBOX || detailReturn == Route.TOOLS) ? 1 : 0);
            default -> 1;
        };
    }

    private NativeShell.Motion motion() {
        String settingsDestination = route == Route.WORKSPACE ? workspacePageName()
                : route == Route.DETAIL ? leadPanel.name() : "";
        int depth = switch (route) {
            case LEAD_EDIT, TASK_EDIT -> 1 + destinationDepth(editorHome);
            case FORM -> 1 + destinationDepth(formReturn);
            case PICK -> 2 + destinationDepth(formReturn);
            case WORKSPACE -> 1 + destinationDepth(workspaceReturn) + workspaceDepth();
            default -> destinationDepth(route);
        };
        NativeShell.Motion movement;
        if (drawnRoute == route && drawnTab == tab && drawnSettings.equals(settingsDestination))
            movement = NativeShell.Motion.SAME;
        else if (drawnRoute == null || route == Route.SIGN)
            movement = NativeShell.Motion.REPLACE;
        else if (drawnRoute == Route.SIGN)
            movement = NativeShell.Motion.ENTER;
        else if (drawnRoute == route && (route == Route.ROOT || route == Route.DETAIL))
            movement = NativeShell.Motion.TAB;
        else
            movement = depth < drawnDepth ? NativeShell.Motion.BACK : NativeShell.Motion.FORWARD;
        drawnRoute = route;
        drawnTab = tab;
        drawnDepth = depth;
        drawnSettings = settingsDestination;
        return movement;
    }

    private void draw() {
        boolean systemDark =
                (activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        String theme = workspaceSettings.appearance(profile == null ? null : profile.optJSONObject("preferences"));
        w.theme(switch (theme) {
            case "dark" -> true;
            case "light" -> false;
            default -> systemDark;
        });
        w.preferences(profile == null ? null : profile.optJSONObject("preferences"));
        boolean leadDraftSheet = formReturn == Route.DETAIL && draft != null && !draft.sourceShared;
        if (route == Route.TASK_EDIT || route == Route.FORM && leadDraftSheet
                || route == Route.PICK && (pickingTaskLead || leadDraftSheet)) {
            showEditor();
            reportVisibleScreen();
            return;
        }
        closeEditor();
        String previous = switch (route) {
            case COMPANIES -> "Leads";
            case COMPANY_LEADS -> "Companies";
            case DETAIL -> detailReturn == Route.COMPANY_LEADS ? "Company leads"
                    : detailReturn == Route.INBOX ? "Notifications" : detailReturn == Route.TOOLS ? "Workspace tools" : TABS[tab];
            case LEAD_EDIT, TASK_EDIT -> editorHome == Route.COMPANY_LEADS ? "Company leads"
                    : editorHome == Route.DETAIL ? "Lead" : editorHome == Route.INBOX ? "Notifications" : TABS[tab];
            case FORM -> formReturn == Route.DETAIL ? "Lead" : "Review";
            case INBOX, TOOLS -> "Today";
            case PICK -> "Review";
            case WORKSPACE -> workspaceDepth() > 0 ? "Settings" : null;
            case ROOT -> tab == REVIEW ? "Today" : null;
            default -> null;
        };
        boolean todayScreen = route == Route.ROOT && tab == 0;
        shell.begin(motion(), previous, todayScreen ? avatar : null, this::back, () -> openSettings(true));
        if (todayScreen) shell.todayHeader(this::tools, cap("leads:read") ? this::openReminderInbox : null);
        host.appearance(w.dark);
        switch (route) {
            case SIGN -> signScreen();
            case ROOT -> {
                switch (tab) {
                    case 0 -> today();
                    case 1 -> leadList(false);
                    case REVIEW -> review();
                    case MAIL -> emails();
                    default -> taskList();
                }
            }
            case TOOLS -> toolDirectory();
            case INBOX -> notificationList();
            case COMPANIES, COMPANY_LEADS -> companyDirectory();
            case WORKSPACE -> workspace();
            case DETAIL -> detail();
            case FORM -> form();
            case PICK -> leadList(true);
            case LEAD_EDIT -> leadEdit();
            case TASK_EDIT -> taskEdit();
        }
        int active = switch (route) {
            case ROOT -> tab == REVIEW ? 0 : tab == MAIL ? 2 : tab;
            case DETAIL -> 1;
            case WORKSPACE -> workspaceDepth() == 0 ? 4 : -1;
            default -> -1;
        };
        boolean hasUnread = active >= 0 && canMail() && mail.loaded
                && mail.items.stream().anyMatch(t -> t.optBoolean("unread"));
        shell.nav(active, hasUnread);
        if (route == Route.ROOT) {
            ScrollView target = shell.scroll;
            int offset = offsets[tab];
            target.post(() -> target.scrollTo(0, offset));
        }
        reportVisibleScreen();
    }
    private void showEditor() {
        boolean first = editor == null;
        if (first) editor = new ActionSheet(w, "");
        else editor.reset();
        var page = shell.body;
        shell.body = editor.content;
        try {
            if (route == Route.PICK) leadList(true);
            else if (route == Route.FORM) form();
            else taskEdit();
        } finally {
            shell.body = page;
        }
        if (first) editor.showEditor(this::back);
    }

    private void closeEditor() {
        if (editor == null) return;
        editor.dismiss();
        editor = null;
    }

    public void release() {
        main.removeCallbacks(check);
        closeEditor();
    }

    private void reportVisibleScreen() {
        if (!foreground || busy || !host.diagnosticsEnabled()) return;
        Screen screen = switch (route) {
            case SIGN -> invitation == null ? Screen.SIGN_IN : Screen.INVITATION;
            case ROOT -> switch (tab) {
                case 0 -> Screen.TODAY;
                case 1 -> Screen.LEADS;
                case REVIEW -> Screen.REVIEW;
                case MAIL -> Screen.EMAIL;
                default -> Screen.TASKS;
            };
            case TOOLS -> Screen.WORKSPACE_TOOLS;
            case INBOX -> Screen.NOTIFICATIONS;
            case COMPANIES -> Screen.COMPANIES;
            case COMPANY_LEADS -> Screen.COMPANY_LEADS;
            case DETAIL -> Screen.LEAD_DETAIL;
            case WORKSPACE -> workspaceSettings.page.screen;
            case PICK -> Screen.LEAD_PICKER;
            case LEAD_EDIT -> editLead == null ? Screen.LEAD_CREATE : Screen.LEAD_EDIT;
            case TASK_EDIT -> editTask == null ? Screen.TASK_CREATE : editingTaskDetails ? Screen.TASK_EDIT
                    : "Completed".equals(s(editTask, "state")) ? Screen.TASK_REOPEN : Screen.TASK_COMPLETE;
            case FORM -> draft == null ? null : "call".equals(draft.kind) ? Screen.CALL_REVIEW
                    : draft.sourceShared ? Screen.SHARED_MESSAGE_REVIEW : Screen.COMMENT_REVIEW;
        };
        boolean demo = host.isDemo();
        if (screen == null || (screen == lastReportedScreen && demo == lastScreenWasDemo)) return;
        lastReportedScreen = screen;
        lastScreenWasDemo = demo;
        ProductAnalytics.screen(screen, demo);
    }
    private void redrawRoot() {
        if (route == Route.ROOT) {
            rememberOffset();
            draw();
        }
    }
    private void add(View v, int top) {
        w.add(shell.body, v, top);
    }
    private void title(String text) {
        if (editor != null) editor.title(text);
        else add(w.heading(text), 0);
    }
    private void eyebrow(String text) {
        TextView e = w.text(text.toUpperCase(Locale.getDefault()), 12, w.muted, true);
        e.setLetterSpacing(.08f);
        add(e, 0);
    }
    private void hint(String value) {
        if (!value.isEmpty())
            add(w.text(value, 15, w.muted, false), 8);
    }
    private void section(String value) {
        TextView h = w.text(value, 21, w.ink, true);
        h.setAccessibilityHeading(true);
        add(h, 20);
    }
    private void action(String name, boolean primary, Runnable r) {
        if (editor != null && primary) editor.footer(w.pill(name, R.drawable.sd_check, true, r));
        else add(w.button(name, primary, r), 10);
    }
    private void toast(String text) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
    }
    private void row(String label, String sub, Runnable click) {
        row(null, null, label, sub, click);
    }
    private void row(String associatedLeadId, String avatarId, String label, String sub, Runnable click) {
        LinearLayout labels = w.column();
        labels.addView(w.text(label, 16, w.ink, true));
        if (!sub.isEmpty())
            labels.addView(w.text(sub, 13, w.muted, false));
        LinearLayout box = labels;
        if (associatedLeadId != null && !associatedLeadId.isBlank()) {
            box = w.row();
            w.avatars.addTo(box, associatedLeadId, avatarId, 44);
            box.addView(labels, w.grow());
        }
        w.pad(box, 4, 10, 4, 10);
        box.setMinimumHeight(w.dp(54));
        box.setGravity(Gravity.CENTER_VERTICAL);
        if (click != null)
            w.clickable(box, w.paper, 8, false, click);
        add(box, 0);
        View line = new View(activity);
        line.setBackgroundColor(w.line);
        shell.body.addView(line, Widgets.MATCH, w.dp(1));
    }
    private void signScreen() {
        if (restoring) {
            LinearLayout waiting=w.row();
            ProgressBar progress=new ProgressBar(activity);
            waiting.addView(progress,w.dp(22),w.dp(22));
            TextView status=w.text("Opening your workspace…",16,w.muted,false);
            w.pad(status,12,0,0,0);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            waiting.addView(status);
            add(waiting,24);
            return;
        }
        welcome.render(shell.body, busy, host.configured(), error, invitation == null ? null : s(invitation, "role"),
                () -> { host.action("SIGN_IN"); authenticate(host::signIn); }, () -> authenticate(host::startDemo),
                () -> authenticate(host::startReview),
                () -> authenticate(cb -> host.acceptInvitation(s(invitation, "id"), cb)), this::signOut,
                this::showDiagnosticsDialog);
    }

    private void showDiagnosticsDialog() {
        LinearLayout controls = w.column();
        w.pad(controls, 24, 6, 24, 0);
        diagnosticsControl(controls);
        new AlertDialog.Builder(activity).setTitle("Usage diagnostics").setView(controls)
                .setPositiveButton("Done", null).show();
    }
    private int workspaceDepth() {
        return workspaceSettings.page == WorkspaceSettings.Page.HOME ? 0 : 1;
    }
    private String workspacePageName() { return workspaceSettings.page.name(); }
    private void workspace() { workspaceSettings.render(shell.body, profile, avatar); }

    private void diagnosticsControl() { diagnosticsControl(shell.body); }

    private void diagnosticsControl(LinearLayout parent) {
        Switch metrics = new Switch(activity);
        metrics.setText("Usage diagnostics");
        metrics.setTextColor(w.ink);
        metrics.setMinHeight(w.dp(48));
        metrics.setEnabled(host.diagnosticsAvailable());
        metrics.setChecked(host.diagnosticsAvailable() && host.diagnosticsEnabled());
        metrics.setOnCheckedChangeListener((v, on) -> {
            host.diagnostics(on);
            lastReportedScreen = null;
            if (on) reportVisibleScreen();
        });
        w.add(parent, metrics, 4);
        w.add(parent, w.text(host.diagnosticsAvailable()
                ? "Google Analytics measures screen visits and sales workflows. Dynatrace records actions, "
                        + "request timings, crash reports and session replay. Dynatrace identifies sessions "
                        + "by your signed-in email or an app-scoped device identifier."
                : "Diagnostics are unavailable in this build.", 15, w.muted, false), 8);
    }
    private void fetch(
            Page page, boolean more, BiConsumer<String, Result<JSONObject>> request, Runnable update) {
        if (page.loading || (more && page.next.isEmpty()))
            return;
        if (!more)
            page.reset();
        int stamp = page.stamp;
        page.loading = true;
        page.errorStatus = 0;
        page.error = "";
        update.run();
        request.accept(more ? page.next : null,
                result(
                        response
                        -> {
                            if (stamp != page.stamp)
                                return;
                            page.loading = false;
                            page.loaded = true;
                            page.historyComplete = response.optBoolean("historyComplete");
                            JSONArray a = response.optJSONArray("items");
                            if (a != null)
                                for (int i = 0; i < a.length(); i++) {
                                    JSONObject x = a.optJSONObject(i);
                                    if (x != null)
                                        page.items.add(x);
                                }
                            page.next = s(response, "nextCursor");
                            update.run();
                        },
                        ex -> {
                            if (stamp != page.stamp)
                                return;
                            page.loading = false;
                            page.loaded = true;
                            page.errorStatus = ex.status;
                            page.error = message(ex);
                            if (accessDenied(ex.status)) {
                                page.items.clear();
                                page.next = "";
                            }
                            update.run();
                        }));
    }
    private void loadTasks(boolean more) {
        fetch(tasks, more, (c, r) -> api().tasks(c, r), () -> {
            if (tab == 0 || tab == 3)
                redrawRoot();
        });
    }
    private void loadLeads(boolean picker, boolean more) {
        Page page = picker ? choices : leads;
        fetch(page, more,
                (c, r) -> {
                    if (!picker && !stageFilter.isEmpty() && LeadFields.visible(fields, "stage"))
                        api().leadsByStage(effectiveSearchField(false), query, stageFilter, c, r);
                    else api().leads(effectiveSearchField(picker), picker ? find : query, c, r);
                }, () -> {
                    if (picker && route == Route.PICK)
                        draw();
                    if (!picker && (tab == 0 || tab == 1))
                        redrawRoot();
                });
    }
    private void footer(Page page, String empty, Runnable more, Runnable retry) {
        if (page.loading || !page.loaded)
            hint("Loading…");
        else if (!page.error.isEmpty()) {
            hint(page.error);
            action("Retry", false, retry);
        } else if (page.items.isEmpty())
            hint(empty);
        if (!page.loading && !page.next.isEmpty() && page.error.isEmpty())
            action("Load more", false, more);
    }
    public void openReminderInbox() {
        pendingInbox = profile == null;
        if (pendingInbox || busy || !cap("leads:read") || draft != null) return;
        rememberOffset();
        route = Route.INBOX;
        inbox.reset();
        loadInbox(false);
    }

    private void loadInbox(boolean more) {
        fetch(inbox, more, api()::notifications, () -> {
            if (route == Route.INBOX) draw();
        });
    }

    private boolean canMail() { return WorkspaceTool.EMAIL.available(profile, host.isDemo()); }

    private void loadMail(boolean more) {
        if (!canMail()) return;
        String filter = List.of("all", "unread", "sent", "unlinked").get(folder);
        fetch(mail, more, (cursor, result) -> api().emailThreads(filter, cursor, result), () -> {
            if (tab == MAIL) redrawRoot();
        });
    }

    private void emails() {
        if (!canMail()) {
            title("Emails");
            hint(host.isDemo() ? "Email is available in the isolated review workspace or a connected account."
                    : "Inbox access is off for this workspace or account.");
            if (WorkspaceTool.WORKSPACE_EMAIL.available(profile, host.isDemo()))
                action("Email settings", false, () -> host.openTool(WorkspaceTool.WORKSPACE_EMAIL, w.dark));
            return;
        }
        add(w.top("Emails", "Compose", R.drawable.sd_edit, () -> host.openMail("new", "", w.dark)), 0);
        var search = w.search("Search conversations", mailQuery);
        add(search, 14);
        var names = new ArrayList<>(List.of("All", "Unread", "Sent"));
        if ("Admin".equals(s(profile.optJSONObject("member"), "role"))) names.add("Unlinked");
        add(w.tabs(names, folder, Widgets.TabStyle.UNDERLINE, "Mailbox ", index -> {
            if (folder == index) return;
            folder = index;
            offsets[MAIL] = 0;
            shell.scroll.scrollTo(0, 0);
            loadMail(false);
        }), 8);
        LinearLayout rows = w.column();
        add(rows, 0);
        renderMail(rows);
        watch(search, value -> {
            mailQuery = value;
            renderMail(rows);
        });
        footer(mail, "No conversations in this mailbox.", () -> loadMail(true), () -> loadMail(false));
    }

    private void renderMail(LinearLayout rows) {
        rows.removeAllViews();
        String needle = mailQuery.trim().toLowerCase(Locale.ROOT);
        for (JSONObject thread : mail.items) {
            var contact = thread.optJSONObject("lead");
            String name = s(contact, "name");
            if (name.isEmpty()) name = s(thread, "correspondent");
            String subject = s(thread, "subject"), preview = s(thread, "preview");
            if (!join(name, subject, preview, s(contact, "company"), s(thread, "correspondent"))
                    .toLowerCase(Locale.ROOT).contains(needle)) continue;
            boolean unread = thread.optBoolean("unread");
            var row = w.row();
            row.setGravity(Gravity.TOP);
            w.clickable(row, w.paper, 12, false, () -> host.openMail("thread", s(thread, "id"), w.dark));
            w.pad(row, 0, 16, 0, 16);
            String id = s(contact, "id");
            if (!id.isEmpty()) w.avatars.addTo(row, id, s(contact, "avatarId"), 44);
            else {
                var image = w.icon(R.drawable.sd_mail, w.muted);
                image.setBackground(w.surface(w.neutral, 24, false));
                w.pad(image, 11, 11, 11, 11);
                var lp = new LinearLayout.LayoutParams(w.dp(44), w.dp(44));
                lp.setMarginEnd(w.dp(12));
                row.addView(image, lp);
            }
            var labels = w.column();
            var sender = w.row();
            sender.addView(w.text(name, 16, w.ink, unread), w.grow());
            String at = s(thread, "updatedAt");
            var time = w.text(dateLabel(at).equals("Today") ? clockLabel(at) : dateLabel(at), 12, unread ? w.blue : w.muted, unread);
            time.setMaxWidth(w.dp(92));
            sender.addView(time, Widgets.WRAP, Widgets.WRAP);
            w.add(labels, sender, 0);
            w.add(labels, w.text(subject.isEmpty() ? "(No subject)" : subject, 15, w.ink, unread), 4);
            var snippet = w.text(preview, 14, w.muted, false);
            snippet.setMaxLines(1);
            snippet.setEllipsize(android.text.TextUtils.TruncateAt.END);
            w.add(labels, snippet, 4);
            if (unread) androidx.core.view.ViewCompat.setStateDescription(row, "Unread");
            row.addView(labels, w.grow());
            w.add(rows, row, 0);
            w.rule(rows);
        }
        if (rows.getChildCount() == 0 && !mail.items.isEmpty())
            w.add(rows, w.text(mail.next.isEmpty() ? "No matching conversations." : "No matches in loaded conversations.", 15, w.muted, false), 18);
    }

    private ZonedDateTime timestamp(String raw) {
        try { return OffsetDateTime.parse(raw).atZoneSameInstant(displayZone()); }
        catch (DateTimeException ignored) { return null; }
    }

    private String clockLabel(String raw) {
        ZonedDateTime z = timestamp(raw);
        return z == null ? "" : z.format(DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()));
    }

    private String dateLabel(String raw) {
        ZonedDateTime z = timestamp(raw);
        if (z == null) return raw;
        LocalDate day = z.toLocalDate(), now = LocalDate.now(displayZone());
        if (day.equals(now)) return "Today";
        if (day.equals(now.minusDays(1))) return "Yesterday";
        if (day.equals(now.plusDays(1))) return "Tomorrow";
        return day.format(DateTimeFormatter.ofPattern(day.getYear() == now.getYear() ? "d MMM" : "d MMM yyyy", Locale.getDefault()));
    }

    private void notificationList() {
        title("Notifications");
        if (!cap("leads:read")) return;
        for (JSONObject notice : inbox.items) {
            boolean read = notice.optBoolean("read", !s(notice, "readAt").isEmpty());
            String id = s(notice, "id");
            row(s(notice, "title"), join(read ? "Read" : "Unread", date(s(notice, "createdAt"), true)), null);
            hint(s(notice, "body"));
            if (!s(notice, "taskId").isEmpty()) {
                action("View task", false, () -> {
                    int stamp = inbox.stamp;
                    api().task(s(notice, "taskId"), result(task -> {
                        if (route != Route.INBOX || inbox.stamp != stamp) return;
                        boolean own = cap("tasks:write") && s(profile.optJSONObject("identity"), "uid").equals(s(task, "recipientUid"));
                        put(task, "canEditOwn", own);
                        taskActions(task);
                    }, ex -> { if (route == Route.INBOX && inbox.stamp == stamp) toast(message(ex)); }));
                });
            } else if (!s(notice, "leadId").isEmpty()) {
                action("View lead", false, () -> openLead(s(notice, "leadId")));
            }
            Button toggle = w.button(read ? "Mark as unread" : "Mark as read", false,
                    () -> changeNotification(id, notice, !read));
            toggle.setEnabled(!updatingNotification);
            add(toggle, 4);
        }
        footer(inbox, "Your inbox is empty.", () -> loadInbox(true), () -> loadInbox(false));
    }

    private void changeNotification(String id, JSONObject notice, boolean read) {
        if (updatingNotification) return;
        updatingNotification = true;
        int stamp = inbox.stamp;
        draw();
        api().setNotificationRead(id, read, result(ignored -> {
            if (inbox.stamp != stamp) return;
            put(notice, "read", read);
            updatingNotification = false;
            if (route == Route.INBOX) draw();
        }, ex -> {
            if (inbox.stamp != stamp) return;
            updatingNotification = false;
            if (route == Route.INBOX) {
                toast(message(ex));
                if (ex.status == 403 || ex.status == 404) loadInbox(false);
                else draw();
            }
        }));
    }

    private void tools() {
        rememberOffset();
        route = Route.TOOLS;
        draw();
    }

    private void toolDirectory() {
        title("Workspace tools");
        toolRow(WorkspaceTool.DASHBOARD, "Pipeline, workload and sales trends");
        toolRow(WorkspaceTool.WORKSHEET, "Filter leads, edit a batch or export a report");
        toolRow(WorkspaceTool.TEAM, "Rep workloads and recent activity");
        toolRow(WorkspaceTool.HYGIENE, "Find missing details and shared contacts");
        toolRow(WorkspaceTool.ASSISTANT, "Ask questions about your leads");
        if (canMail()) row("Emails", "Read and reply to lead conversations", () -> selectTab(MAIL));
        toolRow(WorkspaceTool.IMPORTS, "Map a spreadsheet and review import results");
    }

    private void toolRow(WorkspaceTool tool, String description) {
        if (tool.available(profile, host.isDemo()))
            row(tool.title, description, () -> host.openTool(tool, w.dark));
    }

    public void returnedFromTool(String action, String id) {
        lastReportedScreen = null;
        if (profile == null) return;
        if (tab == MAIL) mail.reset();
        boolean changed = !liveWorkspace() || seenVersion != api().dataVersion();
        if (changed) resetWorkspaceReads();
        if ("archived".equals(action)) { lead=null; showTab(1); return; }
        if (route == Route.DETAIL && (action == null || action.isEmpty())) {
            if (changed) openLead(leadId, leadPanel);
            return;
        }
        if ("lead".equals(action) && cap("leads:read")) { openLead(id); return; }
        if ("newLead".equals(action) && cap("leads:create")) { showTab(1); openLeadEdit(null); return; }
        if ("tasks".equals(action) || "task".equals(action)) {
            showTab(3);
            if ("task".equals(action))
                api().task(id, result(task -> { if (route == Route.ROOT && tab == 3) taskActions(task); },
                        ex -> toast(message(ex))));
            return;
        }
        enter();
    }

    private void invalidateDashboard() {
        dashboardStamp++;
        dashboard = null;
        dashboardLoading = false;
        dashboardError = "";
        dashboardZone = null;
    }

    private void loadDashboardIfNeeded() {
        if (route != Route.ROOT || tab != 0 || !cap("leads:read") || dashboardLoading) return;
        if (!dashboardError.isEmpty()) return;
        if (dashboard == null || !displayZone().equals(dashboardZone)
                || clock.getAsLong() - dashboardLoadedAt >= DASHBOARD_FRESH_MS) loadDashboard();
    }

    private void loadDashboard() {
        if (dashboardLoading || !cap("leads:read")) return;
        int stamp = ++dashboardStamp;
        boolean retry = !dashboardError.isEmpty();
        dashboardLoading = true;
        dashboardError = "";
        dashboardZone = displayZone();
        if (retry || dashboard != null) redrawRoot();
        WorkspaceApi client = api();
        client.dashboard(result(snapshot -> {
            if (stamp != dashboardStamp) return;
            dashboardLoading = false;
            dashboardLoadedAt = clock.getAsLong();
            dashboard = new WorkspaceInsights(w, snapshot, host.isDemo(), canReadScore(),
                    client::dashboardInsights, this::openInsightRecord);
            if (tab == 0) redrawRoot();
        }, ex -> {
            if (stamp != dashboardStamp) return;
            dashboardLoading = false;
            dashboardError = message(ex);
            if (accessDenied(ex.status)) dashboard = null;
            if (tab == 0) redrawRoot();
        }));
    }

    private void openInsightRecord(String type, String id) {
        if ("lead".equals(type)) {
            openLead(id);
            return;
        }
        int stamp = dashboardStamp;
        api().task(id, result(task -> {
            if (route == Route.ROOT && tab == 0 && stamp == dashboardStamp) taskActions(task);
        }, ex -> {
            if (route == Route.ROOT && tab == 0 && stamp == dashboardStamp) toast(message(ex));
        }));
    }

    private void workspaceInsights() {
        LinearLayout header = w.row();
        TextView heading = w.text("Workspace insights", 18, w.ink, true);
        heading.setAccessibilityHeading(true);
        header.addView(heading, w.grow());
        if (dashboard != null && dashboardLoading) {
            header.addView(new ProgressBar(activity), w.dp(24), w.dp(24));
        } else if (dashboard != null && dashboardError.isEmpty()) {
            var refresh = w.iconButton(R.drawable.sd_refresh, "Refresh", w.muted, false, () -> {
                if (liveWorkspace()) {
                    api().invalidateReads();
                    refreshVisible();
                } else loadDashboard();
            });
            header.addView(refresh, w.dp(48), w.dp(48));
            header.addView(w.link(expandedInsights ? "Hide" : "View all", () -> {
                expandedInsights = !expandedInsights;
                redrawRoot();
            }), Widgets.WRAP, Widgets.WRAP);
        }
        add(header, 8);
        if (!dashboardError.isEmpty()) {
            hint(dashboardError);
            action("Retry dashboard", false, this::loadDashboard);
        } else if (dashboard == null) hint("Loading workspace insights…");
        if (dashboard != null) {
            if (!expandedInsights) {
                dashboard.summary(shell.body, () -> selectTab(1), () -> {
                    taskCompleted = todayOnly = false;
                    offsets[3] = 0;
                    selectTab(3);
                }, () -> { expandedInsights = true; redrawRoot(); });
                return;
            }
            dashboard.render(shell.body);
            action("View full dashboard", false, () -> {
                rememberOffset();
                host.openTool(WorkspaceTool.DASHBOARD, w.dark);
            });
        }
    }

    private void today() {
        var heading = w.row();
        heading.addView(w.heading("Today"), w.grow());
        String date = LocalDate.now(displayZone()).format(DateTimeFormatter.ofPattern(
                w.narrow() ? "EEE, d MMM" : "EEEE, d MMM", Locale.getDefault()));
        heading.addView(w.text(date, 13, w.muted, false), Widgets.WRAP, Widgets.WRAP);
        add(heading, 0);
        if (host.isReview()) hint("Review workspace · Fictional records on this device");
        var open = new ArrayList<JSONObject>();
        for (JSONObject task : tasks.items) if ("Pending".equals(s(task, "state"))) open.add(task);
        open.sort(Comparator.comparing(t -> s(t, "dueAt")));
        JSONObject next = open.stream().filter(t -> "outreach".equals(s(t, "kind")) && !s(t,"leadId").isEmpty())
                .findFirst().orElse(open.isEmpty() ? null : open.get(0));
        if (next != null) upNext(next);
        if (cap("leads:read")) workspaceInsights();
        add(w.group("Coming up", "All tasks", () -> {
            taskCompleted = todayOnly = false;
            offsets[3] = 0;
            selectTab(3);
        }), 12);
        int count = 0;
        for (var task : open) {
            if (task == next) continue;
            if (++count > 4) break;
            var row = w.row();
            w.clickable(row, w.paper, 12, false, () -> taskActions(task));
            w.pad(row, 0, 14, 0, 14);
            var person = task.optJSONObject("lead");
            String due = s(task, "dueAt");
            var stamp = w.text("Today".equals(dateLabel(due)) ? clockLabel(due) : dateLabel(due), 13, w.muted, true);
            row.addView(stamp, w.dp(w.narrow() ? 61 : 72), Widgets.WRAP);
            var stripe = new View(activity);
            stripe.setBackground(w.surface(count % 2 == 1 ? w.blue : w.green, 3, false));
            row.addView(stripe, w.dp(3), w.dp(40));
            var words = w.column();
            w.pad(words, 12, 0, 6, 0);
            words.addView(w.text(s(task,"title"), 15.5f, w.ink, true));
            w.add(words, w.text(person == null ? "Private reminder" :
                    join(leadDisplayName(person), visibleValue(person,"company")), 14, w.muted, false), 4);
            row.addView(words, w.grow());
            row.addView(w.icon(R.drawable.ui_arrow, w.muted), w.dp(16), w.dp(16));
            add(row, 0);
            w.rule(shell.body);
        }
        if (!tasks.error.isEmpty()) {
            hint(tasks.error);
            action("Retry agenda", false, () -> loadTasks(false));
        } else if (tasks.loading) hint("Loading tasks…");
        else if (count == 0) hint(next == null ? "No pending tasks on this page." : "No other tasks on this page.");
        add(w.item(R.drawable.ui_review, "Review activity", shared.isEmpty() ? "Calls and shared messages" :
                "1 message waiting for review", () -> selectTab(REVIEW)), 8);
        w.rule(shell.body);
        add(w.item(R.drawable.sd_grid, "Workspace tools", "Reports, imports and more", this::tools), 0);
        if (cap("leads:read")) {
            add(w.group("Leads", "View leads", () -> selectTab(1)), 10);
            if (!query.isEmpty()) hint("Current search · " + query);
            for (int i = 0; i < Math.min(3, leads.items.size()); i++) leadRow(leads.items.get(i), false);
            if (leads.items.isEmpty() && !leads.loading) hint(leads.error.isEmpty() ? "No leads on this page." : leads.error);
        }
    }

    private void upNext(JSONObject task) {
        var person = task.optJSONObject("lead");
        String id = s(task, "leadId"), due = s(task, "dueAt");
        boolean linked = !id.isEmpty() && cap("leads:read");
        boolean callback = linked && "outreach".equals(s(task, "kind")) && cap("activities:write")
                && LeadFields.visible(fields, "phone") && (person == null || callable(person));
        var card = w.column();
        card.setBackground(w.surface(w.pale, 23, false));
        w.pad(card, 17, 16, 17, 16);
        var main = w.row();
        var copy = w.column();
        var key = w.text(join("Up next", "Today".equals(dateLabel(due)) ? clockLabel(due) : date(due, true)), 13, w.blue, true);
        w.leading(key, R.drawable.sd_time, 16);
        copy.addView(key);
        String name = person == null ? "" : visibleValue(person, "name");
        var title = w.text(name.isBlank() ? s(task, "title") : name, 23, w.ink, true);
        title.setLetterSpacing(-.03f);
        w.add(copy, title, 10);
        String sub = callback ? visibleValue(person,"company") : name.isEmpty() ? "" : s(task, "title");
        if (!sub.isEmpty()) w.add(copy, w.text(sub, 14, w.muted, false), 4);
        main.addView(copy, w.grow());
        if (callback && w.textScale() <= 1.25f) {
            var art = new ImageView(activity);
            art.setImageResource(R.drawable.ui_callback);
            if (w.dark) art.setColorFilter(w.blue);
            art.setScaleType(ImageView.ScaleType.FIT_CENTER);
            art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            main.addView(art, w.dp(w.narrow() ? 86 : 142), w.dp(78));
        }
        w.add(card, main, 0);
        boolean stack = w.screenWidth() < 340 || w.textScale() > 1.2f;
        var actions = stack ? w.column() : w.row();
        var first = w.pill(callback ? "Call" : "Open task", callback ? R.drawable.sd_phone : R.drawable.sd_list, true, () -> {
            if (!callback) { taskActions(task); return; }
            api().lead(id, result(record -> {
                if (tab != 0 || route != Route.ROOT) return;
                if (!callable(record)) { toast("Contact details must be reviewed."); return; }
                callOptions(record);
            }, e -> toast(message(e))));
        });
        if (stack) w.add(actions, first, 0); else actions.addView(first, w.slot(0));
        if (linked) {
            var second = w.pill("View lead", R.drawable.sd_launch, false, () -> openLead(id));
            if (stack) w.add(actions, second, 10); else actions.addView(second, w.slot(10));
        }
        w.add(card, actions, 17);
        add(card, 17);
    }

    private void leadRow(JSONObject l, boolean picker) {
        var row = w.row();
        w.clickable(row, w.paper, 12, false, () -> {
            if (!picker) openLead(s(l, "id"));
            else if (pickingTaskLead) {
                if (!callable(l)) {
                    toast("This lead is unavailable for outreach.");
                    return;
                }
                setTaskLead(l);
            } else if (draft != null) {
                route = Route.FORM;
                assignLead(draft, s(l, "id"));
            }
        });
        w.pad(row, 0, 16, 0, 16);
        w.avatars.addTo(row, s(l, "id"), s(l, "avatarId"), w.narrow() ? 42 : 46);
        var words = w.column();
        w.pad(words, 0, 0, 8, 0);
        words.addView(w.text(leadDisplayName(l), 16, w.ink, true));
        String company = visibleValue(l, "company");
        if (!company.isBlank()) w.add(words, w.text(company, 14, w.muted, false), 4);
        row.addView(words, w.grow());
        String stage = visibleValue(l, "stage");
        if (!stage.isBlank()) row.addView(w.phase(stage, false), Widgets.WRAP, Widgets.WRAP);
        add(row, 0);
        w.rule(shell.body);
    }

    private String effectiveSearchField(boolean picker) {
        String key = picker ? "name" : searchField;
        return LeadFields.visible(fields, key) ? key : "all";
    }

    private String searchFieldLabel(String key) {
        return "all".equals(key) ? "All fields" : LeadFields.label(fields, key);
    }

    private void leadList(boolean picker) {
        if (picker) {
            title("Choose lead");
            if (pickingTaskLead)
                add(w.item(R.drawable.sd_task, "Private reminder", "No linked lead", () -> setTaskLead(null)), 0);
        }
        else add(w.top("Leads", "New lead", R.drawable.sd_plus,
                cap("leads:read") && cap("leads:create") ? () -> openLeadEdit(null) : null), 0);
        if (!cap("leads:read")) {
            hint("Your role cannot read leads.");
            return;
        }
        if (fields == null) {
            if (fieldsLoading) hint("Loading workspace fields…");
            else action("Retry workspace fields", false, () -> { fetchFields(); draw(); });
            return;
        }
        LinearLayout search = w.row();
        String searchKey = effectiveSearchField(picker);
        EditText field = w.search("name".equals(searchKey) ? "Search leads" : "Search " +
                searchFieldLabel(searchKey).toLowerCase(Locale.getDefault()), picker ? find : query);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.addView(field, w.grow());
        Runnable submit = () -> {
            String term = field.getText().toString().trim();
            if (picker)
                find = term;
            else
                query = term;
            ((InputMethodManager) activity.getSystemService(Activity.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(field.getWindowToken(), 0);
            if (!picker)
                offsets[1] = 0;
            if (!term.isEmpty() && !(picker ? choices : leads).loading)
                ProductAnalytics.event(Event.LEAD_SEARCHED, host.isDemo());
            (picker ? choices : leads).reset();
            loadLeads(picker, false);
        };
        field.setOnEditorActionListener((v, id, e) -> {
            if (id == EditorInfo.IME_ACTION_SEARCH) {
                submit.run();
                return true;
            }
            return false;
        });
        if (!picker) {
            var filter = w.iconButton(R.drawable.sd_sliders, "Filter leads", w.ink, false, () -> leadFilters(searchKey));
            w.clickable(filter, w.neutral, 16, false, () -> leadFilters(searchKey));
            var params = new LinearLayout.LayoutParams(w.dp(50), w.dp(50));
            params.setMarginStart(w.dp(10));
            search.addView(filter, params);
        }
        add(search, 14);
        if (!picker && LeadFields.visible(fields, "stage")) {
            List<String> stages = new ArrayList<>(List.of("All"));
            var allowed = choicesFor("stage");
            for (String label : List.of("New", "Qualified", "Proposal")) if (allowed.contains(label)) stages.add(label);
            for (String label : allowed) if (stages.size() < 4 && !stages.contains(label)) stages.add(label);
            if (!stageFilter.isEmpty() && !stages.contains(stageFilter)) {
                if (stages.size() == 4) stages.remove(3);
                stages.add(stageFilter);
            }
            if (stages.size() > 1) add(w.tabs(stages, stageFilter.isEmpty() ? 0 : stages.indexOf(stageFilter),
                    Widgets.TabStyle.CHIPS, "Stage ", index -> filterLeads(index == 0 ? "" : stages.get(index))), 8);
        }
        Page page = picker ? choices : leads;
        if (w.book && !picker) {
            java.util.TreeMap<String, java.util.List<JSONObject>> index = new java.util.TreeMap<>();
            for (JSONObject lead : page.items) {
                String name = leadDisplayName(lead).trim();
                String initial = name.isEmpty() ? "#" : name.substring(0, name.offsetByCodePoints(0,1)).toUpperCase(Locale.getDefault());
                index.computeIfAbsent(initial, ignored -> new java.util.ArrayList<>()).add(lead);
            }
            for (var entry : index.entrySet()) {
                section(entry.getKey());
                entry.getValue().sort(java.util.Comparator.comparing(this::leadDisplayName, String.CASE_INSENSITIVE_ORDER));
                for (JSONObject lead : entry.getValue()) leadRow(lead, false);
            }
        } else for (JSONObject item : page.items) leadRow(item, picker);
        footer(page, "No matching leads.", () -> loadLeads(picker, true), () -> loadLeads(picker, false));
        if (!picker) {
            add(w.item(R.drawable.sd_grid, "Companies", "Browse by company", this::openCompanies), 10);
            if (WorkspaceTool.WORKSHEET.available(profile, host.isDemo()))
                add(w.item(R.drawable.sd_file, "Lead worksheet", "Review and export records",
                        () -> host.openTool(WorkspaceTool.WORKSHEET, w.dark)), 0);
        }
    }
    private void filterLeads(String stage) {
        if (stage.equals(stageFilter)) return;
        stageFilter = stage;
        offsets[1] = 0;
        shell.scroll.scrollTo(0, 0);
        leads.reset();
        loadLeads(false, false);
    }

    private void leadFilters(String currentField) {
        ActionSheet sheet = new ActionSheet(w, "Filter leads");
        var keys = new ArrayList<String>();
        for (String key : List.of("name", "company", "phone", "email", "location", "zone"))
            if (LeadFields.visible(fields, key)) keys.add(key);
        keys.add("all");
        sheet.option(R.drawable.sd_search, "Search field", searchFieldLabel(currentField), () ->
                new AlertDialog.Builder(activity).setTitle("Search leads by")
                        .setItems(keys.stream().map(this::searchFieldLabel).toArray(String[]::new), (dialog, index) -> {
                            searchField = keys.get(index);
                            query = "";
                            leads.reset();
                            loadLeads(false, false);
                        }).show());
        if (LeadFields.visible(fields, "stage")) {
            var options = new ArrayList<>(choicesFor("stage"));
            options.add(0, "All");
            sheet.option(R.drawable.sd_list, "Stage", stageFilter.isEmpty() ? "All" : stageFilter,
                    () -> new AlertDialog.Builder(activity).setTitle("Stage")
                            .setItems(options.toArray(new String[0]), (d, i) -> filterLeads(i == 0 ? "" : options.get(i))).show());
        }
        sheet.option(R.drawable.sd_grid, "Companies", "", this::openCompanies);
        if (WorkspaceTool.WORKSHEET.available(profile, host.isDemo()))
            sheet.option(R.drawable.sd_file, "Lead worksheet", "", () -> host.openTool(WorkspaceTool.WORKSHEET, w.dark));
        sheet.show();
    }

    private void openCompanies() {
        rememberOffset();
        companies.reset();
        companyMembers.reset();
        companyQuery = selectedCompany = error = "";
        route = Route.COMPANIES;
        enter();
    }

    private void loadCompanyPage(boolean more) {
        if (!cap("leads:read") || !LeadFields.visible(fields, "company")) return;
        Route requested = route;
        if (requested != Route.COMPANIES && requested != Route.COMPANY_LEADS) return;
        Page page = requested == Route.COMPANIES ? companies : companyMembers;
        fetch(page, more, requested == Route.COMPANIES
                        ? (cursor, result) -> api().companies(companyQuery, cursor, result)
                        : (cursor, result) -> api().companyLeads(selectedCompany, cursor, result),
                () -> { if (route == requested) draw(); });
    }

    private void companyDirectory() {
        boolean directory = route == Route.COMPANIES;
        title(directory ? "Companies" : selectedCompany);
        if (!cap("leads:read")) { hint("Your role cannot read leads."); return; }
        if (fields == null) {
            hint(error.isEmpty() ? "Loading workspace fields…" : error);
            if (!error.isEmpty()) action("Retry", false, () -> { error = ""; fetchFields(); draw(); });
            return;
        }
        if (!LeadFields.visible(fields, "company")) {
            hint("The company field is hidden in workspace settings.");
            return;
        }
        Page page = directory ? companies : companyMembers;
        if (directory) {
            LinearLayout search = w.row();
            EditText field = w.input(companyQuery, false);
            field.setHint("Search by company name");
            field.setContentDescription(field.getHint());
            field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(200)});
            field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            search.addView(field, w.grow());
            Runnable submit = () -> {
                ((InputMethodManager) activity.getSystemService(Activity.INPUT_METHOD_SERVICE))
                        .hideSoftInputFromWindow(field.getWindowToken(), 0);
                companyQuery = field.getText().toString().trim();
                companies.reset();
                loadCompanyPage(false);
            };
            field.setOnEditorActionListener((v, id, event) -> {
                if (id != EditorInfo.IME_ACTION_SEARCH) return false;
                submit.run();
                return true;
            });
            search.addView(w.button("Search", false, submit));
            add(search, 12);
            Set<String> keys = new HashSet<>();
            for (JSONObject item : companies.items) {
                String name = s(item, "name");
                if (!name.isEmpty() && keys.add(s(item, "key"))) row(name, "", () -> {
                    selectedCompany = name;
                    companyMembers.reset();
                    route = Route.COMPANY_LEADS;
                    enter();
                });
            }
        } else {
            if (cap("leads:create")) action("Add lead", true, () -> openLeadEdit(null));
            section("Company leads");
            for (JSONObject item : companyMembers.items) leadRow(item, false);
        }
        footer(page, directory ? "No matching companies." : "No active leads for this company.",
                () -> loadCompanyPage(true), () -> loadCompanyPage(!page.next.isEmpty()));
    }

    private void openLead(String id) { openLead(id, LeadPanel.ACTIVITY); }

    private void openLead(String id, LeadPanel panel) {
        if (id.isEmpty())
            return;
        rememberOffset();
        host.action("OPEN_LEAD");
        if (route != Route.DETAIL && !(route == Route.FORM && formReturn == Route.DETAIL)) {
            detailReturn = switch (route) {
                case INBOX, COMPANY_LEADS, TOOLS -> route;
                default -> Route.ROOT;
            };
        }
        route = Route.DETAIL;
        leadId = id;
        lead = null;
        error = "";
        timeline.reset();
        for (Page page : leadPages.values()) page.reset();
        leadPages.clear();
        leadPages.put(LeadPanel.ACTIVITY, timeline);
        leadPanel = panel;
        activityFilter = "All";
        score = null;
        scoreError = "";
        scoreLoading = false;
        loadDetail();
        fetchFields();
    }
    private void loadDetail() { loadDetail(null); }

    private void loadDetail(Route interrupted) {
        int serial = ++detailStamp;
        String id = leadId;
        detailLoading = true;
        error = "";
        draw();
        api().lead(id, result(value -> {
            if (serial != detailStamp) return;
            lead = value;
            detailLoading = false;
            if (route == Route.DETAIL) {
                if (interrupted != null) route = interrupted;
                draw();
                if (route == Route.DETAIL) ensureLeadPanel();
            } else if (route == Route.ROOT || route == Route.COMPANY_LEADS) {
                enter();
            }
        }, ex -> {
            if (serial != detailStamp) return;
            lead = null;
            detailLoading = false;
            error = message(ex);
            if (accessDenied(ex.status)) {
                resetLeadLists();
                for (Page related : leadPages.values()) related.reset();
                score = null;
                discardRevokedDraft(id);
            }
            if (route == Route.DETAIL) draw();
            else if (route == Route.ROOT || route == Route.COMPANY_LEADS) enter();
        }));
    }

    private static boolean accessDenied(int status) { return status == 401 || status == 403 || status == 404; }

    private void resetLeadLists() {
        invalidateDashboard();
        for (Page list : new Page[] {leads, choices, tasks, companies, companyMembers, mail}) list.reset();
    }

    private void discardRevokedDraft(String id) {
        if (draft != null && id.equals(draft.leadId)) {
            if (draft.sourceShared) shared = "";
            draft = null;
        }
        if (id.equals(s(editLead, "id"))) {
            editLead = null;
            leadDraft.clear();
            customDraft = new JSONObject();
        }
        if (id.equals(editLink)) {
            editTask = null;
            taskLead = null;
            editLink = taskTitle = taskNote = "";
        }
        String receipt = pending();
        if (!receipt.isEmpty()) try {
            JSONObject saved = new JSONObject(receipt);
            if (id.equals(s(saved, "lead")) || ("updateLead".equals(s(saved, "op")) && id.equals(s(saved, "id"))))
                writes.edit().remove(scope()).apply();
        } catch (JSONException ignored) { /* Unrelated recovery remains available from Review. */ }
    }

    private void recheckLead(LeadPanel deniedPanel) {
        // A related endpoint can lose access after the original record was loaded.
        // Preserve that endpoint's error until an explicit retry, even when the parent still permits access.
        lead = null;
        resetLeadLists();
        for (Map.Entry<LeadPanel, Page> group : leadPages.entrySet())
            if (group.getKey() != deniedPanel) group.getValue().reset();
        if (deniedPanel != LeadPanel.SCORE) { score = null; scoreError = ""; }
        scoreLoading = false;
        Route interrupted = null;
        if ((route == Route.LEAD_EDIT && leadId.equals(s(editLead, "id")))
                || (route == Route.TASK_EDIT && leadId.equals(editLink))
                || ((route == Route.FORM || route == Route.PICK) && draft != null && leadId.equals(draft.leadId))) {
            interrupted = route;
            route = Route.DETAIL;
        }
        loadDetail(interrupted);
    }

    private void ensureLeadPanel() {
        if (leadPanel == LeadPanel.SCORE) {
            if (score == null && !scoreLoading && scoreError.isEmpty()) loadScore();
        } else if (leadPanel.collection != null) {
            Page page = leadPages.computeIfAbsent(leadPanel, ignored -> new Page());
            if (!page.loaded && !page.loading) loadLeadPage(leadPanel, false);
            else if (leadPanel == LeadPanel.ACTIVITY && page.loaded) loadLeadSummary();
        }
    }

    private void loadLeadPage(LeadPanel panel, boolean more) {
        String id = leadId;
        Page page = leadPages.computeIfAbsent(panel, ignored -> new Page());
        int stamp = detailStamp;
        fetch(page, more, (cursor, r) -> api().leadCollection(id, panel.collection, cursor, r), () -> {
            if (stamp != detailStamp || !id.equals(leadId)) return;
            if (accessDenied(page.errorStatus)) {
                page.errorStatus = 0;
                recheckLead(panel);
                return;
            }
            if (route != Route.DETAIL) return;
            if (panel == leadPanel || (panel == LeadPanel.TASKS && leadPanel == LeadPanel.ACTIVITY && page.loaded)) draw();
            if (panel == LeadPanel.ACTIVITY && page.loaded && page.error.isEmpty() && leadPanel == panel)
                loadLeadSummary();
        });
    }

    private void loadLeadSummary() {
        if (lead == null || leadPages.values().stream().anyMatch(p -> !p.error.isEmpty()) || !scoreError.isEmpty()) return;
        int stamp = detailStamp;
        var work = leadPages.computeIfAbsent(LeadPanel.TASKS, ignored -> new Page());
        if (!work.loaded && !work.loading) loadLeadPage(LeadPanel.TASKS, false);
        if (stamp == detailStamp && score == null && !scoreLoading && canReadScore()) loadScore();
    }

    private boolean canReadScore() {
        JSONObject member = profile == null ? null : profile.optJSONObject("member");
        JSONObject access = member == null ? null : member.optJSONObject("leadFeatureAccess");
        return cap("leads:read") && (access == null || access.optBoolean("intelligence", true));
    }

    private void loadScore() {
        if (!canReadScore() || scoreLoading) return;
        int stamp = detailStamp;
        scoreLoading = true;
        scoreError = "";
        api().leadScore(leadId, result(value -> {
            if (detailStamp != stamp) return;
            score = value;
            scoreLoading = false;
            if (route == Route.DETAIL) draw();
        }, ex -> {
            if (detailStamp != stamp) return;
            scoreLoading = false;
            score = null;
            scoreError = message(ex);
            if (accessDenied(ex.status) && !"INTELLIGENCE_DISABLED".equals(ex.code)) {
                recheckLead(LeadPanel.SCORE);
                return;
            }
            if (route == Route.DETAIL) draw();
        }));
    }
    private static boolean callable(JSONObject l) {
        return l != null && !l.optBoolean("doNotContact") && !l.optBoolean("needsReview")
                && !l.optBoolean("archived");
    }
    private void detail() {
        if (lead == null) {
            title("Lead");
            hint(detailLoading ? "Loading lead…" : error);
            if (!detailLoading)
                action("Retry", false, this::loadDetail);
            return;
        }
        if (!busy && !lead.optBoolean("archived") && cap("leads:edit"))
            shell.headerAction(R.drawable.sd_edit, "Edit lead", () -> openLeadEdit(lead));
        if (!busy) shell.headerAction(R.drawable.sd_dots, "Lead actions", this::moreLeadActions);
        LinearLayout identity = w.row();
        // Older backends omit avatarId. A null field advertises support and selects the default.
        JSONObject displayed = lead;
        int version = displayed.optInt("version");
        boolean canChoose = displayed.has("avatarId") && version > 0 && cap("leads:edit")
                && !displayed.optBoolean("archived") && !busy && !detailLoading;
        w.avatars.addToHeader(identity, leadId, s(displayed, "avatarId"), leadDisplayName(displayed), w.narrow() ? 64 : 81, !canChoose ? null : chosen -> {
            if (route != Route.DETAIL || lead != displayed || detailLoading || busy) {
                toast("Lead changed. Reopen the icon picker.");
                return;
            }
            submitRecord("updateLead", leadId, "",
                    obj("avatarId", chosen == null ? JSONObject.NULL : chosen, "expectedVersion", version));
        });
        LinearLayout labels = w.column();
        TextView name = w.heading(leadDisplayName(lead));
        name.setTextSize((w.narrow() ? 24 : 28) * w.scale);
        labels.addView(name);
        String company = join(visibleValue(lead, "jobTitle"), visibleValue(lead, "company"));
        if (!company.isEmpty()) w.add(labels, w.text(company, 15, w.muted, false), 3);
        var chips = w.row();
        String stage = visibleValue(lead, "stage");
        if (!stage.isEmpty()) {
            boolean edit = canChangeStage();
            var target = w.row();
            target.addView(w.phase(stage, edit), Widgets.WRAP, Widgets.WRAP);
            target.setMinimumHeight(w.dp(48));
            if (edit) {
                w.clickable(target, w.paper, 16, false, this::changeStage);
                target.setContentDescription("Change stage, " + stage);
            }
            chips.addView(target, Widgets.WRAP, Widgets.WRAP);
        }
        if (canReadScore()) {
            String number = score == null || score.isNull("score") ? "" : s(score, "score");
            TextView mark = w.link(number.isEmpty() ? "Score" : (w.narrow() ? "" : "Score ") + number,
                    () -> panel(LeadPanel.SCORE));
            mark.setContentDescription("Lead score" + (number.isEmpty() ? "" : " " + number + " out of 100"));
            mark.setTextColor(w.muted);
            mark.setTextSize(13 * w.scale);
            mark.setCompoundDrawablesRelative(w.symbol(R.drawable.sd_gauge, w.green, 17), null, null, null);
            mark.setCompoundDrawablePadding(w.dp(4));
            w.pad(mark, 8, 0, 0, 0);
            chips.addView(mark, Widgets.WRAP, Widgets.WRAP);
        }
        if (chips.getChildCount() > 0) w.add(labels, chips, 1);
        identity.addView(labels, w.grow());
        add(identity, 0);
        if (fields != null) {
            for (String key : LeadFields.strings(fields.optJSONArray("headerFields"))) {
                if (!LeadFields.visible(fields, key) || Arrays.asList("name", "jobTitle", "company", "stage").contains(key)) continue;
                String value = leadFieldValue(key);
                if (!value.isEmpty()) hint(LeadFields.label(fields, key) + " · " + value);
            }
        }
        if (!callable(lead))
            hint(lead.optBoolean("doNotContact") ? join("Do not contact", s(lead, "suppressionReason"))
                    : lead.optBoolean("archived") ? "Archived lead" : "Contact details need review");

        if (busy) hint("Saving changes…");
        else if (!lead.optBoolean("archived")) leadActions();
        var primary = List.of(LeadPanel.ACTIVITY, LeadPanel.INFO, LeadPanel.TASKS, LeadPanel.FILES);
        add(w.tabs(List.of("Activity", "Details", "Tasks", "Files"), primary.indexOf(leadPanel),
                Widgets.TabStyle.UNDERLINE, "Lead ", index -> panel(primary.get(index))), 12);
        if (leadPanel == LeadPanel.INFO) { leadOverview(); return; }
        if (leadPanel == LeadPanel.SCORE) { showLeadScore(); return; }
        Page page = leadPages.computeIfAbsent(leadPanel, ignored -> new Page());
        if (leadPanel == LeadPanel.ACTIVITY) {
            nextFollowUp();
            if (!"All".equals(activityFilter)) add(w.link("Showing " + activityFilter + " · Clear", () -> {
                activityFilter = "All";
                draw();
            }), 4);
        } else if (leadPanel == LeadPanel.TASKS && cap("tasks:write") && !lead.optBoolean("archived")) {
            add(w.group("Follow-ups", "Add task", () -> openTaskEdit(leadId)), 8);
        } else section(leadPanel.label);

        String previousDay = null;
        int shown = 0;
        for (JSONObject item : page.items) {
            if (leadPanel == LeadPanel.ACTIVITY) {
                String type = s(item, "type");
                if ("Comments".equals(activityFilter) && !"note".equals(type)
                        || "Calls".equals(activityFilter) && !"call".equals(type)) continue;
                JSONObject reminder = item.optJSONObject("autoReminder");
                if ("Review".equals(activityFilter) && !Arrays.asList("Pending", "Failed", "NeedsReview").contains(s(reminder, "status"))) continue;
                String raw = s(item, "createdAt");
                String day = item.optBoolean("imported") ? "Imported" : dateLabel(raw);
                if (!day.equals(previousDay)) {
                    if (!day.isEmpty()) add(w.text(day, 13, w.muted, true), 18);
                    previousDay = day;
                }
                boolean call = "call".equals(type), note = "note".equals(type);
                String label = call ? join("Call", s(item, "outcome")) : note ? "Note added"
                        : "email".equals(type) ? "Email" : "Lead updated";
                var row = w.row();
                row.setGravity(Gravity.TOP);
                int tint = call ? w.green : note ? w.amber : w.blue;
                var icon = w.icon(call ? R.drawable.sd_phone : note ? R.drawable.sd_note
                        : "email".equals(type) ? R.drawable.sd_mail : R.drawable.ui_leads, tint);
                icon.setBackground(w.surface(androidx.core.graphics.ColorUtils.blendARGB(w.paper, tint, .1f), 22, false));
                w.pad(icon, 10, 10, 10, 10);
                row.addView(icon, w.dp(38), w.dp(38));
                var words = w.column();
                w.pad(words, 12, 2, 0, 6);
                var heading = w.row();
                heading.addView(w.text(label, 16, w.ink, true), w.grow());
                if (!item.optBoolean("imported"))
                    heading.addView(w.text(clockLabel(raw), 12, w.muted, false), Widgets.WRAP, Widgets.WRAP);
                w.add(words, heading, 0);
                String status = s(reminder, "status");
                String disposition = s(item, "disposition");
                String text = join(s(item, "notes"), "None".equals(disposition) ? "" : disposition,
                        "NoAction".equals(status) ? "" : join(status, s(reminder, "message")));
                if (!text.isEmpty()) w.add(words, w.text(text, 14.5f, w.muted, false), 5);
                row.addView(words, w.grow());
                add(row, 14);
            } else if (leadPanel == LeadPanel.TASKS) {
                taskRow(item, true);
            } else if (leadPanel == LeadPanel.JOURNEY) {
                String from = s(item, "from"), to = s(item, "to");
                row(from.isEmpty() ? to : from + " → " + to, date(s(item, "createdAt"), true), null);
            } else {
                row(s(item, "name"), join(android.text.format.Formatter.formatShortFileSize(activity, item.optLong("size")),
                        date(s(item, "createdAt"), true)), null);
            }
            shown++;
        }
        if (leadPanel == LeadPanel.JOURNEY && page.loaded && page.error.isEmpty() && !page.historyComplete)
            hint("Earlier stage changes may be unavailable.");
        if (shown == 0 && !page.items.isEmpty()) hint("No matching activity on these pages.");
        if (leadPanel == LeadPanel.TASKS && !host.isDemo() && cap("assignments:write") && cap("leads:edit") && !lead.optBoolean("archived"))
            action("Task assignments", false, () -> host.openLeadTool(leadId, "tasks", w.dark));
        if (leadPanel == LeadPanel.FILES)
            action("Manage files", false, () -> host.openLeadTool(leadId, "files", w.dark));
        footer(page, "No " + (leadPanel == LeadPanel.ACTIVITY ? "activity" : leadPanel == LeadPanel.JOURNEY ? "stage changes"
                : leadPanel.label.toLowerCase(Locale.ROOT)) + " yet.", () -> loadLeadPage(leadPanel, true),
                () -> loadLeadPage(leadPanel, false));
    }

    private void panel(LeadPanel panel) {
        leadPanel = panel;
        draw();
        ensureLeadPanel();
    }

    private boolean canChangeStage() {
        return cap("leads:edit") && !busy && lead != null && !lead.optBoolean("archived")
                && lead.optInt("version") > 0 && LeadFields.visible(fields, "stage") && !choicesFor("stage").isEmpty();
    }

    private void changeStage() {
        if (!canChangeStage()) return;
        var sheet = new ActionSheet(w, "Change stage");
        sheet.contact(leadId, s(lead, "avatarId"), leadDisplayName(lead), visibleValue(lead, "company"));
        JSONObject record = lead;
        String current = s(lead, "stage");
        for (String stage : choicesFor("stage")) {
            sheet.choice(stage, current.equals(stage), () -> {
                if (stage.equals(current)) return;
                if (lead != record || route != Route.DETAIL || !canChangeStage()) {
                    toast("The lead changed. Choose the stage again.");
                    return;
                }
                submitRecord("updateLead", leadId, "", obj("stage", stage, "expectedVersion", record.optInt("version")));
            });
        }
        sheet.show();
    }

    private void moreLeadActions() {
        var menu = new ActionSheet(w, "Lead actions");
        if (canChangeStage()) menu.option(R.drawable.sd_sliders, "Change stage", visibleValue(lead, "stage"), this::changeStage);
        menu.option(R.drawable.sd_time, "Stage history", "", () -> panel(LeadPanel.JOURNEY));
        if (canReadScore()) menu.option(R.drawable.sd_gauge, "Lead score", "", () -> panel(LeadPanel.SCORE));
        menu.option(R.drawable.sd_list, "Filter activity", activityFilter, () -> {
            String[] filters = {"All", "Comments", "Calls", "Review"};
            new AlertDialog.Builder(activity).setTitle("Show activity").setItems(filters, (d, i) -> {
                activityFilter = filters[i];
                panel(LeadPanel.ACTIVITY);
            }).show();
        });
        if (!host.isDemo()) {
            menu.option(R.drawable.sd_bell, "Activity & reminders", "", () -> host.openLeadTool(leadId, "timeline", w.dark));
            if (!lead.optBoolean("archived") && cap("leads:edit"))
                menu.option(R.drawable.sd_settings, "Manage lead", "", () -> host.openLeadTool(leadId, "manage", w.dark));
        }
        menu.show();
    }

    private void callOptions(JSONObject record) {
        if (!callable(record) || !cap("activities:write")) return;
        var sheet = new ActionSheet(w, "Call " + leadDisplayName(record));
        String phone = visibleValue(record, "phone"), id = s(record, "id");
        if (!phone.isEmpty())
            sheet.option(R.drawable.sd_phone, "Call lead", phone, () -> { host.action("DIAL"); host.dial(phone, id); });
        sheet.option(R.drawable.sd_note, "Log call", "", () -> {
            host.action("LOG_CALL");
            launchDraft(new Draft("call"), id, route);
        });
        if (!phone.isEmpty() && host.enterpriseCalls())
            sheet.option(R.drawable.sd_time, "Import call details", "", () -> host.importCall(id, phone));
        sheet.show();
    }

    private void leadActions() {
        var buttons = new ArrayList<View>();
        if (cap("activities:write") && callable(lead))
            buttons.add(tile("Call", R.drawable.sd_phone, () -> callOptions(lead)));
        if (callable(lead) && !visibleValue(lead, "email").isEmpty() && (canMail() || host.isDemo()))
            buttons.add(tile("Email", R.drawable.sd_mail, () -> {
                if (canMail()) host.openMail("compose", leadId, w.dark);
                else toast("Use the isolated review workspace to try email.");
            }));
        if (cap("activities:write"))
            buttons.add(tile("Note", R.drawable.sd_note, () -> launchDraft(new Draft("note"), leadId, Route.DETAIL)));
        if (cap("tasks:write"))
            buttons.add(tile("Task", R.drawable.sd_task, () -> openTaskEdit(leadId)));
        int columns = buttons.size() == 4 && (w.textScale() > 1.45f || w.screenWidth() < 360 && w.textScale() > 1.15f) ? 2 : 4;
        for (int i = 0; i < buttons.size(); i += columns) {
            var line = w.row();
            for (int n = i; n < Math.min(i + columns, buttons.size()); n++)
                line.addView(buttons.get(n), w.slot(n == i ? 0 : w.narrow() ? 7 : 10));
            add(line, i == 0 ? 14 : 8);
        }
    }

    private View tile(String title, int icon, Runnable press) {
        var box = w.column();
        box.setGravity(Gravity.CENTER);
        box.setMinimumHeight(w.dp(w.narrow() ? 70 : 76));
        w.clickable(box, w.pale, 16, false, press);
        w.pad(box, 3, 10, 3, 10);
        box.addView(w.icon(icon, w.blue), w.dp(22), w.dp(22));
        var label = w.text(title, 14, w.blue, true);
        label.setGravity(Gravity.CENTER);
        w.add(box, label, 7);
        box.setContentDescription(title);
        return box;
    }

    private void nextFollowUp() {
        Page work = leadPages.get(LeadPanel.TASKS);
        if (work == null) return;
        var next = work.items.stream().filter(t -> "Pending".equals(s(t, "state")))
                .min(Comparator.comparing(t -> s(t, "dueAt"))).orElse(null);
        if (next == null) return;
        String due = s(next, "dueAt");
        ZonedDateTime date = timestamp(due);
        var row = w.row();
        w.clickable(row, w.card, 18, true, () -> taskActions(next));
        w.pad(row, 14, 14, 14, 14);
        var calendar = w.column();
        calendar.setGravity(Gravity.CENTER);
        calendar.setBackground(w.surface(w.neutral, 12, false));
        if (date != null) {
            calendar.addView(w.text(date.format(DateTimeFormatter.ofPattern("MMM")).toUpperCase(Locale.getDefault()), 11, w.blue, true));
            calendar.addView(w.text(Integer.toString(date.getDayOfMonth()), 18, w.ink, true));
        }
        row.addView(calendar, w.dp(44), w.dp(48));
        var labels = w.column();
        w.pad(labels, 13, 0, 8, 0);
        labels.addView(w.text(s(next, "title"), 15, w.ink, true));
        w.add(labels, w.text(join(dateLabel(due), clockLabel(due)), 14, w.muted, false), 4);
        row.addView(labels, w.grow());
        row.addView(w.icon(R.drawable.ui_arrow, w.muted), w.dp(17), w.dp(17));
        add(row, 18);
    }

    private String leadDisplayName(JSONObject record) {
        String name = visibleValue(record, "name");
        return name.isEmpty() ? "Lead" : name;
    }

    private String leadFieldValue(String key) {
        String value = LeadFields.value(lead, key);
        if (!"assignedToUid".equals(key)) return value;
        if (value.isEmpty()) return "Unassigned";
        JSONObject identity = profile.optJSONObject("identity");
        if (value.equals(s(identity, "uid"))) {
            String name = s(identity, "name");
            return name.isEmpty() ? "You" : name;
        }
        return "Assigned member";
    }

    private String visibleValue(JSONObject record, String key) {
        return LeadFields.visible(fields, key) ? s(record, key) : "";
    }

    private void leadOverview() {
        if (fields == null) {
            hint(fieldsLoading ? "Loading workspace fields…" : error);
            if (!fieldsLoading) action("Retry workspace fields", false, () -> { fetchFields(); draw(); });
            return;
        }
        String mobile = visibleValue(lead, "phone");
        String email = visibleValue(lead, "email");
        if (!mobile.isBlank()) {
            add(w.item(R.drawable.sd_phone, mobile, LeadFields.label(fields, "phone"),
                    callable(lead) && cap("activities:write") ? () -> callOptions(lead) : null), 4);
            w.rule(shell.body);
        }
        if (!email.isBlank()) {
            add(w.item(R.drawable.sd_mail, email, LeadFields.label(fields, "email"),
                    canMail() && callable(lead) ? () -> host.openMail("compose", leadId, w.dark) : null), 0);
            w.rule(shell.body);
        }
        add(w.group("Lead details", "Edit", !lead.optBoolean("archived") && cap("leads:edit")
                ? () -> openLeadEdit(lead) : null), 12);
        var keys = new ArrayList<>(LeadFields.CONTACT);
        keys.addAll(LeadFields.ENQUIRY);
        LinearLayout pair = null;
        for (String key : LeadFields.ordered(fields, keys)) {
            if ("phone".equals(key) || "email".equals(key) || !LeadFields.visible(fields, key)) continue;
            String value = leadFieldValue(key);
            if (value.isBlank()) continue;
            if (key.endsWith("At")) value = date(value, true);
            boolean full = w.narrow() || value.length() > 27 || key.contains("omment") || key.startsWith("followUp");
            if (full || pair == null) {
                pair = w.row();
                pair.setGravity(Gravity.TOP);
                add(pair, 14);
            }
            var cell = w.column();
            cell.addView(w.text(LeadFields.label(fields, key), 13, w.muted, false));
            w.add(cell, w.text(value, 15, w.ink, true), 4);
            var params = w.grow();
            if (pair.getChildCount() > 0) params.setMarginStart(w.dp(14));
            pair.addView(cell, params);
            if (full || pair.getChildCount() == 2) pair = null;
        }
        add(w.item(R.drawable.sd_time, "Stage history", visibleValue(lead,"stage"),
                () -> panel(LeadPanel.JOURNEY)), 14);
        if (canReadScore()) add(w.item(R.drawable.sd_gauge, "Lead score", score == null ? "" : s(score, "score"),
                () -> panel(LeadPanel.SCORE)), 0);
        boolean started = false;
        List<JSONObject> custom = LeadFields.custom(fields);
        Map<String, JSONObject> definitions = new LinkedHashMap<>();
        for (JSONObject field : custom) definitions.put(s(field, "id"), field);
        for (String key : LeadFields.ordered(fields, new ArrayList<>(definitions.keySet()))) {
            String value = LeadFields.value(lead, key);
            if (value.isEmpty() || !LeadFields.visible(fields, key)) continue;
            if (!started) { section("Additional information"); started = true; }
            JSONObject field = definitions.get(key);
            row(s(field, "label") + (field.optBoolean("deleted") ? " (retired)" : ""), value, null);
        }
    }

    private void showLeadScore() {
        section("Lead score");
        if (!host.isDemo() && cap("leads:edit") && !lead.optBoolean("archived"))
            action("Score details and refresh", false, () -> host.openLeadTool(leadId, "score", w.dark));
        if (!scoreError.isEmpty()) {
            hint(scoreError);
            action("Retry score", false, () -> { loadScore(); draw(); });
            return;
        }
        if (score == null) { hint("Loading score…"); return; }
        String status = s(score, "status");
        if (score.isNull("score") || "Disabled".equals(status)) hint("Disabled".equals(status) ? "Scoring disabled" : join("Unscored", status));
        else row(score.optString("score") + " / 100", join(s(score, "band"), status), null);
        if (!"Ready".equals(status)) return;
        if (score.optBoolean("hasRisk")) hint("Reported risk");
        if (!score.isNull("score") && score.has("fit") && score.has("intent") && score.has("penalty"))
            hint(join("Fit " + score.optInt("fit"), "Intent " + score.optInt("intent"), "Risk penalty " + score.optInt("penalty")));
        if (score.has("totalFactors"))
            hint(score.optInt("knownFactors") + " of " + score.optInt("totalFactors") + " factors have reported evidence.");
        if (!s(score, "scoredAt").isEmpty()) hint(date(s(score, "scoredAt"), true));
        JSONArray factors = score.optJSONArray("factors");
        if (factors == null) return;
        for (int i = 0; i < factors.length(); i++) {
            JSONObject factor = factors.optJSONObject(i);
            if (factor == null) continue;
            String state = switch (s(factor, "state")) {
                case "present" -> "Reported match"; case "not_met" -> "Reported as not met";
                case "conflict" -> "Conflicting evidence"; default -> "Not recorded";
            };
            JSONArray evidence = factor.optJSONArray("evidence");
            List<String> notes = new ArrayList<>();
            notes.add(state);
            if (evidence != null) for (int j = 0; j < evidence.length(); j++) {
                String quote = s(evidence.optJSONObject(j), "quote");
                if (!quote.isEmpty()) notes.add(quote);
            }
            row(s(factor, "label"), String.join("\n", notes), null);
        }
    }
    private void review() {
        title("Review activity");
        if (!pending().isEmpty()) {
            section("Unconfirmed save");
            hint("Check the result of your last activity request before submitting another.");
            hint(error);
            if (busy)
                hint("Saving…");
            else
                action("Review pending save", true, this::restorePending);
            return;
        }
        if (!cap("activities:write") || !cap("leads:read")) {
            hint("Your workspace role has read-only access to activity.");
            return;
        }
        if (!shared.isEmpty()) {
            section("Shared message");
            hint(shared);
            action("Review message", true, () -> {
                host.action("REVIEW_MESSAGE");
                Draft d = new Draft("note");
                d.notes = shared;
                d.sourceShared = true;
                d.sourceText = shared;
                launchDraft(d, "", Route.ROOT);
            });
            action("Dismiss shared message", false, () -> {
                shared = "";
                draw();
            });
        } else
            hint("Share selected text to SalesDrone from a messaging app, or paste it into a new comment.");
        action("New comment", false, () -> launchDraft(new Draft("note"), "", Route.ROOT));
        action("Log call", false, () -> {
            host.action("LOG_CALL");
            launchDraft(new Draft("call"), "", Route.ROOT);
        });
    }
    private void launchDraft(Draft fresh, String id, Route origin) {
        if (!pending().isEmpty()) {
            formReturn = origin;
            restorePending();
            return;
        }
        formReturn = origin;
        draft = fresh;
        route = Route.FORM;
        if (fresh.sourceShared) ProductAnalytics.event(Event.SHARED_MESSAGE_REVIEWED, host.isDemo());
        error = "";
        if (!id.isEmpty())
            assignLead(fresh, id);
        else
            draw();
        if ("call".equals(fresh.kind))
            fetchFields();
    }
    private void fetchFields() {
        if (fields != null || fieldsLoading)
            return;
        fieldsLoading = true;
        int stamp = ++fieldsStamp;
        api().fieldOptions(result(
                x
                -> {
                    if (stamp != fieldsStamp) return;
                    fields = x;
                    fieldsLoading = false;
                    if (route == Route.COMPANIES || route == Route.COMPANY_LEADS) { enter(); return; }
                    if (route == Route.FORM || route == Route.LEAD_EDIT || route == Route.DETAIL || route == Route.ROOT || route == Route.PICK)
                        draw();
                },
                ex -> {
                    if (stamp != fieldsStamp) return;
                    fieldsLoading = false;
                    if (route == Route.COMPANIES || route == Route.COMPANY_LEADS) {
                        error = message(ex);
                        draw();
                        return;
                    }
                    if (draft != null)
                        draft.message = message(ex);
                    if (route == Route.LEAD_EDIT || route == Route.DETAIL)
                        error = message(ex);
                    if (route == Route.FORM || route == Route.LEAD_EDIT || route == Route.DETAIL || route == Route.ROOT || route == Route.PICK)
                        draw();
                }));
    }
    private void assignLead(Draft d, String id) {
        d.leadId = "";
        d.avatarId = "";
        d.version = 0;
        d.message = "Loading lead…";
        draw();
        api().lead(id,
                result(
                        l
                        -> {
                            if (draft != d || route != Route.FORM)
                                return;
                            if (l.optBoolean("archived") || "call".equals(d.kind) && !callable(l)) {
                                d.message = "This lead is unavailable for this activity.";
                                draw();
                                return;
                            }
                            d.leadId = id;
                            d.leadName = leadDisplayName(l);
                            d.avatarId = s(l, "avatarId");
                            d.version = l.optInt("version");
                            d.message =
                                    d.stale ? "Lead refreshed. Review your edits, then save again." : "";
                            if (formReturn == Route.DETAIL) {
                                leadId = id;
                                lead = l;
                            }
                            draw();
                        },
                        ex -> {
                            if (draft == d && route == Route.FORM) {
                                d.message = message(ex);
                                draw();
                            }
                        }));
    }
    private static void watch(EditText e, Consumer<String> changed) {
        e.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int count, int after) {}
            public void onTextChanged(CharSequence s, int st, int before, int count) {
                changed.accept(s.toString());
            }
            public void afterTextChanged(Editable e) {}
        });
    }
    private EditText input(String label, String value, boolean multi, int limit, Consumer<String> update) {
        add(w.text(label, 14, w.ink, true), 13);
        EditText e = w.input(value, multi);
        e.setContentDescription(label);
        e.setFilters(new InputFilter[] {new InputFilter.LengthFilter(limit)});
        watch(e, update);
        add(e, 4);
        return e;
    }
    private void form() {
        Draft d = draft;
        if (d == null)
            return;
        boolean call = "call".equals(d.kind);
        title(call ? "Log call" : d.sourceShared ? "Review message" : "Add note");
        if (!d.message.isEmpty())
            hint(d.message);
        if (d.locked) {
            hint("This exact activity was already submitted. Retry to confirm the result.");
            hint(d.notes);
            action(busy ? "Saving…" : "Retry original save", true, () -> {
                if (!busy)
                    sendActivity(d);
            });
            return;
        }
        Runnable choose = () -> chooseRecordLead(false);
        if (!d.leadId.isEmpty()) {
            String name = LeadFields.visible(fields, "name") ? d.leadName : "";
            row(d.leadId, d.avatarId, name.isEmpty() ? "Lead" : name,
                    d.leadId.equals(leadId) ? visibleValue(lead, "company") : "Choose lead", choose);
        } else action("Choose lead", false, choose);
        if (call) {
            JSONObject values = fields == null ? null : fields.optJSONObject("values");
            JSONArray a = values == null ? null : values.optJSONArray("outcome");
            if (a == null || a.length() == 0) {
                hint(fieldsLoading ? "Loading call outcomes…" : "Call outcomes unavailable.");
                if (!fieldsLoading)
                    action("Reload outcomes", false, () -> {
                        fields = null;
                        fetchFields();
                    });
            } else
                action(d.outcome.isEmpty() ? "Choose outcome" : d.outcome, false, () -> {
                    String[] options = new String[a.length()];
                    for (int i = 0; i < a.length(); i++) options[i] = a.optString(i);
                    new AlertDialog.Builder(activity)
                            .setTitle("Call outcome")
                            .setItems(options,
                                    (x, i) -> {
                                        d.outcome = options[i];
                                        draw();
                                    })
                            .show();
                });
            if (d.duration >= 0)
                hint("Call duration: " + d.duration + " seconds");
        }
        input(call ? "Call notes" : "Note", d.notes, true, 4000, value -> d.notes = value)
                .setHint(call ? "What did you discuss?" : "What would you like to remember?");
        action(call ? "Save call" : "Save note", true, () -> {
            if (d.leadId.isEmpty() || d.version <= 0) {
                toast("Choose a lead first.");
                return;
            }
            if (call && d.outcome.isEmpty()) {
                toast("Choose a call outcome.");
                return;
            }
            if (!call && d.notes.trim().isEmpty()) {
                toast("Enter a comment.");
                return;
            }
            d.sent = obj("type", d.kind, "notes", d.notes.trim(), "expectedVersion", d.version);
            try {
                if (call) {
                    d.sent.put("outcome", d.outcome);
                    if (d.duration >= 0)
                        d.sent.put("durationSeconds", d.duration);
                }
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
            d.key = UUID.randomUUID().toString();
            d.locked = true;
            if (!writes.edit()
                            .putString(scope(),
                                    obj("lead", d.leadId, "name", d.leadName, "key", d.key, "body", d.sent,
                                            "issued", System.currentTimeMillis())
                                            .toString())
                            .commit()) {
                d.locked = false;
                toast("Device storage could not save your pending request.");
                return;
            }
            host.action(call ? "SAVE_CALL" : "SAVE_COMMENT");
            sendActivity(d);
        });
    }
    private String pending() {
        return profile == null ? "" : writes.getString(scope(), "");
    }
    private void restorePending() {
        String value = pending();
        if (value.isEmpty())
            return;
        try {
            JSONObject x = new JSONObject(value);
            JSONObject body = x.getJSONObject("body");
            if (x.has("op")) {
                if (System.currentTimeMillis() - x.getLong("issued") >= 7L * 24 * 60 * 60 * 1000) {
                    writes.edit().remove(scope()).apply();
                    toast("Check the workspace for the original change before submitting again.");
                    route = Route.ROOT;
                    enter();
                    return;
                }
                tab = 2;
                route = Route.ROOT;
                draw();
                new AlertDialog.Builder(activity)
                        .setTitle("Confirm pending update")
                        .setMessage("Retry the original request to confirm whether the change was saved.")
                        .setNegativeButton("Later", null)
                        .setPositiveButton("Retry", (dlg, b) -> sendRecord(x))
                        .show();
                return;
            }
            Draft d = new Draft(body.getString("type"));
            d.leadId = x.getString("lead");
            d.leadName = x.optString("name");
            d.key = x.getString("key");
            d.sent = body;
            d.notes = s(body, "notes");
            d.version = body.optInt("expectedVersion");
            d.outcome = s(body, "outcome");
            d.duration = body.optInt("durationSeconds", -1);
            d.locked = true;
            if (System.currentTimeMillis() - x.getLong("issued") >= 7L * 24 * 60 * 60 * 1000) {
                writes.edit().remove(scope()).apply();
                toast("Review the lead timeline before entering this activity again.");
                openLead(d.leadId);
                return;
            }
            draft = d;
            route = Route.FORM;
            formReturn = Route.ROOT;
            draw();
        } catch (JSONException e) {
            writes.edit().remove(scope()).apply();
            toast("The pending save could not be reopened. Check the lead timeline.");
        }
    }
    private void sendActivity(Draft d) {
        if (busy)
            return;
        busy = true;
        draw();
        Event saved = "call".equals(d.kind) ? Event.CALL_LOGGED : Event.COMMENT_SAVED;
        ProductAnalytics.Completion completion = ProductAnalytics.begin(saved, host.isDemo());
        api().addActivity(d.leadId, d.sent, d.key,
                result(
                        x
                        -> {
                            busy = false;
                            confirmWrite(d.key, completion);
                            if (d.sourceShared && shared.equals(d.sourceText))
                                shared = "";
                            draft = null;
                            leads.reset();
                            tasks.reset();
                            toast("Saved to lead timeline");
                            openLead(d.leadId, LeadPanel.ACTIVITY);
                        },
                        ex -> {
                            busy = false;
                            d.message = message(ex);
                            if (ex.status >= 400 && ex.status < 500 && ex.status != 408
                                    && ex.status != 429) {
                                writes.edit().remove(scope()).apply();
                                d.locked = false;
                                d.key = "";
                                if (ex.status == 401 || ex.status == 403 || ex.status == 404) {
                                    draft = null;
                                    shared = "";
                                    lead = null;
                                    leads.reset();
                                    tasks.reset();
                                    tab = 2;
                                    route = Route.ROOT;
                                    toast(message(ex));
                                    enter();
                                    return;
                                }
                                if ("STALE_VERSION".equals(ex.code)) {
                                    d.stale = true;
                                    assignLead(d, d.leadId);
                                    return;
                                }
                            }
                            draw();
                        }));
    }
    private void taskList() {
        add(w.top("Tasks", "New task", R.drawable.sd_plus,
                cap("tasks:write") ? () -> openTaskEdit("") : null), 0);
        add(w.tabs(List.of("Today", "Open", "Done"), taskCompleted ? 2 : todayOnly ? 0 : 1,
                Widgets.TabStyle.SEGMENT, "Tasks ", index -> {
                    taskCompleted = index == 2;
                    todayOnly = index == 0;
                    offsets[3] = 0;
                    draw();
                }), 15);
        var groups = new LinkedHashMap<String, ArrayList<JSONObject>>();
        for (JSONObject task : tasks.items) {
            if (!(taskCompleted ? "Completed" : "Pending").equals(s(task, "state"))) continue;
            String day = dateLabel(s(task, "dueAt"));
            if (todayOnly && !"Today".equals(day)) continue;
            groups.computeIfAbsent(day, ignored -> new ArrayList<>()).add(task);
        }
        for (var group : groups.entrySet()) {
            var heading = w.row();
            var items = group.getValue();
            String day = "Today".equals(group.getKey()) ? LocalDate.now(displayZone())
                    .format(DateTimeFormatter.ofPattern("EEEE, d MMM", Locale.getDefault())) : group.getKey();
            heading.addView(w.text(day.isBlank() ? "No date" : day, 18, w.ink, true), w.grow());
            heading.addView(w.text(items.size() + (items.size() == 1 ? " task" : " tasks"), 13, w.muted, false), Widgets.WRAP, Widgets.WRAP);
            add(heading, 25);
            for (JSONObject task : items) taskRow(task, false);
        }
        if (groups.isEmpty() && tasks.loaded && !tasks.items.isEmpty()) {
            hint(todayOnly ? "No tasks due today on this page." : taskCompleted ?
                    "No completed tasks on this page." : "No open tasks on this page.");
            if (todayOnly) add(w.link("View all open tasks", () -> { todayOnly = false; draw(); }), 4);
        }
        footer(tasks, "No tasks to show.", () -> loadTasks(true), () -> loadTasks(false));
    }

    private void taskRow(JSONObject task, boolean onLead) {
        boolean done = "Completed".equals(s(task, "state"));
        var person = task.optJSONObject("lead");
        var row = w.row();
        var control = w.iconButton(done ? R.drawable.sd_done : R.drawable.sd_circle,
                (done ? "Reopen " : "Complete ") + s(task, "title"), done ? w.green : w.muted, false,
                () -> taskActions(task));
        boolean canUpdate = ownTask(task) ? cap("tasks:write") : task.optBoolean("canManage") && cap("leads:edit");
        if (canUpdate && (done || "Pending".equals(s(task, "state"))))
            control.setOnClickListener(v -> taskUpdate(task));
        else control.setContentDescription("Task actions");
        var params = new LinearLayout.LayoutParams(w.dp(48), w.dp(48));
        params.setMarginStart(-w.dp(9));
        row.addView(control, params);
        var detail = w.row();
        w.clickable(detail, w.paper, 12, false, () -> taskActions(task));
        w.pad(detail, 0, 17, 0, 17);
        var words = w.column();
        w.pad(words, 0, 0, 8, 0);
        var title = w.text(s(task, "title"), 15.5f, done ? w.muted : w.ink, true);
        if (done) title.setPaintFlags(title.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
        words.addView(title);
        String detailText = onLead ? join(dateLabel(s(task,"dueAt")), s(task.optJSONObject("responsible"),"name"), s(task, "state"))
                : person == null ? "Private reminder" : leadDisplayName(person);
        w.add(words, w.text(join(detailText, clockLabel(s(task, "dueAt"))), 14, w.muted, false), 5);
        detail.addView(words, w.grow());
        if (onLead || person == null) detail.addView(w.icon(R.drawable.ui_arrow, w.muted), w.dp(17), w.dp(17));
        else {
            w.avatars.addTo(detail, s(person, "id"), s(person,"avatarId"), 38, 0);
        }
        row.addView(detail, w.grow());
        add(row, 0);
        w.rule(shell.body);
    }

    private void taskUpdate(JSONObject task) {
        host.action("OPEN_EDIT_TASK");
        editingTaskDetails = false;
        editTask = task;
        editLink = s(task, "leadId");
        taskNote = "";
        editDue = LocalDateTime.now().plusDays(1).withSecond(0).withNano(0);
        editorHome = route;
        route = Route.TASK_EDIT;
        error = "";
        draw();
    }

    private boolean ownTask(JSONObject task) {
        return task.has("canEditOwn") ? task.optBoolean("canEditOwn")
                : !s(task, "recipientUid").isEmpty() && s(task, "recipientUid").equals(s(profile.optJSONObject("identity"), "uid"));
    }

    private void taskActions(JSONObject t) {
        boolean own = ownTask(t),
                manage = own ? cap("tasks:write") : t.optBoolean("canManage") && cap("leads:edit");
        boolean completed = "Completed".equals(s(t, "state"));
        var actions = new ActionSheet(w, s(t, "title"));
        w.add(actions.content, w.text(join(date(s(t, "dueAt"), true), s(t, "state")), 15, w.muted, false), 0);
        if (manage && ("Pending".equals(s(t, "state")) || completed))
            actions.option(R.drawable.sd_done, completed ? "Reopen task" : "Complete task", "", () -> taskUpdate(t));
        if (!s(t, "leadId").isEmpty() && cap("leads:read"))
            actions.option(R.drawable.ui_leads, "Open lead", "", () -> openLead(s(t, "leadId")));
        if (manage && (own || !completed)) {
            actions.option(R.drawable.sd_edit, own ? "Edit task details" : "Reschedule task", "", () -> {
                editTask = t;
                editingTaskDetails = true;
                taskTitle = s(t, "title");
                taskKind = s(t, "kind");
                taskNote = "";
                editLink = s(t, "leadId");
                try { originalDue = Instant.parse(s(t, "dueAt")).atZone(ZoneId.systemDefault()).toLocalDateTime(); }
                catch (DateTimeException ex) { originalDue = null; }
                editDue = originalDue == null ? LocalDateTime.now().plusDays(1) : originalDue;
                editorHome = route;
                route = Route.TASK_EDIT;
                error = "";
                draw();
            });
            if (own) actions.option(R.drawable.sd_archive, "Delete task", "", () -> {
                new AlertDialog.Builder(activity).setTitle("Delete this task?").setMessage(s(t, "title"))
                        .setNegativeButton("Keep task", null).setPositiveButton("Delete task", (a, b) ->
                                submitRecord("deleteTask", s(t, "id"), s(t, "leadId"),
                                        obj("expectedVersion", t.optInt("version")))).show();
            });
        }
        actions.show();
    }

    private boolean editingTaskDetails;
    private LocalDateTime originalDue;
    private Route editorHome = Route.ROOT;
    private JSONObject editLead, editTask;
    private String taskKind = "";
    private String editLink = "", taskTitle = "", taskNote = "";
    private LocalDateTime editDue;
    private LocalDate enquiryDate;
    private JSONObject customDraft = new JSONObject();
    private final Map<String, String> leadDraft = new HashMap<>();
    private boolean expandedLeadForm;
    private static final List<String> MAIN_FIELDS = Arrays.asList("name", "phone", "company", "source", "enquiryDate");
    private static final List<String> EXTRA_FIELDS = Arrays.asList("email", "jobTitle", "countryCode", "website",
            "location", "zone", "legacyStatus", "stage", "initialDiscussion");

    private void openLeadEdit(JSONObject l) {
        host.action(l == null ? "OPEN_CREATE_LEAD" : "OPEN_EDIT_LEAD");
        rememberOffset();
        editorHome = route;
        editLead = l;
        leadDraft.clear();
        for (List<String> group : Arrays.asList(MAIN_FIELDS, EXTRA_FIELDS))
            for (String key : group) leadDraft.put(key, s(l, key));
        if (l == null) {
            leadDraft.put("stage", "New");
            if (route == Route.COMPANY_LEADS && LeadFields.visible(fields, "company"))
                leadDraft.put("company", selectedCompany);
        }
        enquiryDate = l == null ? LocalDate.now() : parseDate(s(l, "enquiryDate"));
        customDraft = obj();
        JSONObject saved = l == null ? null : l.optJSONObject("customFields");
        if (saved != null) for (Iterator<String> keys = saved.keys(); keys.hasNext();) {
            String key = keys.next();
            put(customDraft, key, saved.opt(key));
        }
        expandedLeadForm = false;
        route = Route.LEAD_EDIT;
        error = "";
        fetchFields();
        draw();
    }

    private LocalDate parseDate(String text) {
        try { return text.isEmpty() ? null : LocalDate.parse(text); }
        catch (DateTimeException ignored) { return null; }
    }

    private void leadEdit() {
        title(editLead == null ? "Add lead" : "Edit lead");
        hint(error);
        if (fields == null) {
            if (fieldsLoading) hint("Loading workspace fields…");
            else action("Retry workspace fields", false, () -> { error = ""; fetchFields(); draw(); });
            return;
        }
        for (String key : LeadFields.ordered(fields, MAIN_FIELDS)) showStandardLeadField(key);
        for (JSONObject field : editableCustomFields())
            if (field.optBoolean("required")) showCustomField(field);
        action(expandedLeadForm ? "Fewer fields" : "More fields", false, () -> { expandedLeadForm = !expandedLeadForm; draw(); });
        if (expandedLeadForm) {
            for (String key : LeadFields.ordered(fields, EXTRA_FIELDS)) showStandardLeadField(key);
            for (JSONObject field : editableCustomFields())
                if (!field.optBoolean("required")) showCustomField(field);
        }
        action("Save lead", true, this::saveLeadForm);
    }

    private List<String> choicesFor(String key) {
        JSONObject values = fields == null ? null : fields.optJSONObject("values");
        return LeadFields.strings(values == null ? null : values.optJSONArray(key));
    }

    private String formValue(String key) {
        String value = leadDraft.getOrDefault(key, "");
        if ("countryCode".equals(key) && editLead == null && value.isEmpty()) {
            List<String> codes = choicesFor(key);
            if (!codes.isEmpty()) return codes.get(0);
        }
        return value;
    }

    private void showStandardLeadField(String key) {
        if (!LeadFields.visible(fields, key) && !("phone".equals(key) && editLead == null)
                && !("stage".equals(key) && editLead != null)) return;
        String label = LeadFields.label(fields, key), value = formValue(key);
        if ("enquiryDate".equals(key)) {
            dateButton(label, enquiryDate, selected -> enquiryDate = selected);
        } else if (Arrays.asList("source", "countryCode", "stage").contains(key) && !choicesFor(key).isEmpty()) {
            List<String> options = new ArrayList<>(choicesFor(key));
            if (!value.isEmpty() && !options.contains(value)) options.add(0, value);
            action(label + " · " + (value.isEmpty() ? "Choose" : value), false, () ->
                new AlertDialog.Builder(activity).setTitle(label).setItems(options.toArray(new String[0]), (dlg, i) -> {
                    leadDraft.put(key, options.get(i)); draw();
                }).show());
        } else {
            boolean longText = "initialDiscussion".equals(key);
            int limit = switch (key) { case "phone" -> 40; case "website" -> 300; case "email" -> 254; default -> longText ? 4000 : 200; };
            EditText editor = input(label, value, longText, limit, text -> leadDraft.put(key, text));
            if ("email".equals(key)) editor.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
            if ("phone".equals(key)) editor.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        }
    }

    private void saveLeadForm() {
        try {
            boolean create = editLead == null;
            String email = formValue("email").trim(), phone = formValue("phone").trim();
            if (create && LeadFields.visible(fields, "source") && !choicesFor("source").isEmpty() && formValue("source").isEmpty())
                throw new ApiError(400, "SOURCE", "Choose " + LeadFields.label(fields, "source") + ".");
            if (!email.isEmpty() && !email.equals(s(editLead, "email")) && !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches())
                throw new ApiError(400, "EMAIL", "Enter a valid email address.");
            if (!create && !phone.isEmpty() && !phone.equals(s(editLead, "phone")) && !LeadCreateInput.validPhone(phone))
                throw new ApiError(400, "PHONE", "Enter a phone number with 7 to 15 digits.");
            if (!create && !editLead.optBoolean("needsReview") && (phone.isEmpty() && email.isEmpty() || enquiryDate == null))
                throw new ApiError(400, "CONTACT", "Enter a phone number or email and choose the enquiry date.");
            JSONObject changes = new JSONObject();
            for (String key : leadDraft.keySet()) {
                if ("enquiryDate".equals(key)) continue;
                String value = formValue(key).trim();
                if (create ? !value.isEmpty() : !value.equals(s(editLead, key))) put(changes, key, value);
            }
            String newDate = enquiryDate == null ? "" : enquiryDate.toString();
            if (create || !newDate.equals(s(editLead, "enquiryDate"))) put(changes, "enquiryDate", newDate);
            JSONObject custom = customFieldValues();
            if (custom.length() > 0) put(changes, "customFields", custom);
            if (create) {
                LeadCreateInput.validate(changes);
                submitRecord("createLead", "", "", changes);
            } else {
                if (changes.length() == 0) { route = editorHome; draw(); return; }
                put(changes, "expectedVersion", editLead.optInt("version"));
                submitRecord("updateLead", s(editLead, "id"), "", changes);
            }
        } catch (ApiError validation) { toast(message(validation)); }
    }

    private List<JSONObject> editableCustomFields() {
        List<JSONObject> out = new ArrayList<>();
        for (JSONObject field : LeadFields.custom(fields))
            if (!field.optBoolean("deleted") && LeadFields.visible(fields, s(field, "id"))) out.add(field);
        List<String> order = LeadFields.strings(fields.optJSONArray("fieldOrder"));
        out.sort(Comparator.comparingInt(field -> { int pos = order.indexOf(s(field, "id")); return pos < 0 ? Integer.MAX_VALUE : pos; }));
        return out;
    }

    private void dateButton(String label, LocalDate selected, Consumer<LocalDate> update) {
        dateButton(label, selected, update, false);
    }

    private void dateButton(String label, LocalDate selected, Consumer<LocalDate> update, boolean allowClear) {
        LocalDate initial = selected == null ? LocalDate.now() : selected;
        String date = selected == null ? "Choose date" : selected.format(
                DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM));
        action(label + " · " + date, false, () -> {
            DatePickerDialog picker = new DatePickerDialog(activity, (view, year, month, day) -> {
                update.accept(LocalDate.of(year, month + 1, day));
                draw();
            }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth());
            if (allowClear && selected != null) picker.setButton(DatePickerDialog.BUTTON_NEUTRAL, "Clear", (dialog, which) -> {
                update.accept(null);
                draw();
            });
            picker.show();
        });
    }

    private void showCustomField(JSONObject field) {
        String id = s(field, "id"), label = s(field, "label"), type = s(field, "type");
        String value = s(customDraft, id);
        switch (type) {
            case "date" -> dateButton(label, parseDate(value),
                    date -> put(customDraft, id, date == null ? JSONObject.NULL : date.toString()), !field.optBoolean("required"));
            case "checkbox" -> {
                CheckBox box = new CheckBox(activity);
                box.setText(label);
                box.setTextColor(w.ink);
                box.setChecked(customDraft.optBoolean(id));
                box.setOnCheckedChangeListener((button, checked) -> put(customDraft, id, checked));
                add(box, 8);
            }
            case "select", "multiSelect" -> {
                JSONArray options = field.optJSONArray("options");
                if (options == null) return;
                String[] items = new String[options.length()];
                for (int i = 0; i < items.length; i++) items[i] = options.optString(i);
                boolean multiple = "multiSelect".equals(type);
                JSONArray saved = customDraft.optJSONArray(id);
                String display = value;
                List<String> selected = new ArrayList<>();
                if (multiple) {
                    if (saved != null) {
                        for (int i = 0; i < saved.length(); i++) selected.add(saved.optString(i));
                    }
                    display = String.join(", ", selected);
                }
                action(label + " · " + (display.isEmpty() ? "Choose" : display), false, () -> {
                    AlertDialog.Builder builder = new AlertDialog.Builder(activity).setTitle(label);
                    if (multiple) {
                        boolean[] checked = new boolean[items.length];
                        for (int i = 0; i < items.length; i++) checked[i] = selected.contains(items[i]);
                        builder.setMultiChoiceItems(items, checked, (dialog, index, on) -> checked[index] = on)
                                .setPositiveButton("Done", (dialog, which) -> {
                                    JSONArray choices = new JSONArray();
                                    for (int i = 0; i < items.length; i++) if (checked[i]) choices.put(items[i]);
                                    put(customDraft, id, choices);
                                    draw();
                                });
                    } else {
                        builder.setItems(items, (dialog, which) -> { put(customDraft, id, items[which]); draw(); });
                        if (!field.optBoolean("required") && !value.isEmpty())
                            builder.setNeutralButton("Clear", (dialog, which) -> { put(customDraft, id, JSONObject.NULL); draw(); });
                    }
                    builder.setNegativeButton("Cancel", null).show();
                });
            }
            default -> {
                boolean multiline = "textarea".equals(type);
                EditText input = input(label, value, multiline, multiline ? 4000 : 500,
                        text -> put(customDraft, id, text));
                if ("phone".equals(type)) input.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
                if ("number".equals(type)) input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                        | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
            }
        }
    }

    private JSONObject customFieldValues() throws ApiError {
        JSONObject values = new JSONObject();
        for (JSONObject field : editableCustomFields()) {
            String id = s(field, "id"), label = s(field, "label"), type = s(field, "type");
            Object value = customDraft.opt(id);
            if (value instanceof String) value = ((String) value).trim();
            JSONObject previous = editLead == null ? null : editLead.optJSONObject("customFields");
            Object prior = previous == null ? null : previous.opt(id);
            boolean empty = value == null || value == JSONObject.NULL || "".equals(value)
                    || (value instanceof JSONArray array && array.length() == 0);
            if (field.optBoolean("required") && (empty || Boolean.FALSE.equals(value))) {
                throw new ApiError(400, "CUSTOM_FIELD_REQUIRED", label + " is required.");
            }
            if (Objects.equals(value, prior) || (!empty && prior != null && value.toString().equals(prior.toString()))) {
                continue;
            }
            if (empty) {
                if (prior != null && prior != JSONObject.NULL) put(values, id, JSONObject.NULL);
                continue;
            }
            if (value instanceof JSONArray && ((JSONArray) value).length() > 30)
                throw new ApiError(400, "CUSTOM_FIELD", "Choose up to 30 options for " + label + ".");
            if ("phone".equals(type) && !LeadCreateInput.validPhone(value.toString()))
                throw new ApiError(400, "CUSTOM_FIELD", "Enter a valid phone number for " + label + ".");
            if ("number".equals(type)) {
                try {
                    double number = Double.parseDouble(value.toString());
                    if (!Double.isFinite(number)) throw new NumberFormatException();
                    value = number;
                } catch (NumberFormatException e) {
                    throw new ApiError(400, "CUSTOM_FIELD", "Enter a number for " + label + ".");
                }
            }
            put(values, id, value);
        }
        return values;
    }
    private boolean pickingTaskLead;
    private JSONObject taskLead;

    private void chooseRecordLead(boolean forTask) {
        pickingTaskLead = forTask;
        route = Route.PICK;
        find = "";
        choices.reset();
        if (fields == null) fetchFields();
        draw();
        loadLeads(true, false);
    }

    private void setTaskLead(JSONObject selected) {
        if (route != Route.PICK || !pickingTaskLead) return;
        taskLead = selected;
        editLink = selected == null ? "" : s(selected, "id");
        pickingTaskLead = false;
        route = Route.TASK_EDIT;
        draw();
    }

    private void openTaskEdit(String link) {
        host.action("OPEN_CREATE_TASK");
        rememberOffset();
        editorHome = route;
        route = Route.TASK_EDIT;
        editTask = null;
        editingTaskDetails = false;
        taskTitle = "";
        taskNote = "";
        editLink = link;
        taskLead = link.isEmpty() ? null : lead;
        editDue = LocalDateTime.now().plusDays(1).withSecond(0).withNano(0);
        error = "";
        draw();
    }
    private void chooseTime() {
        new DatePickerDialog(activity,
                (v, y, m, d)
                        -> new TimePickerDialog(activity,
                                (t, h, min)
                                        -> {
                                    editDue = LocalDateTime.of(y, m + 1, d, h, min);
                                    draw();
                                },
                                editDue.getHour(), editDue.getMinute(),
                                android.text.format.DateFormat.is24HourFormat(activity))
                                .show(),
                editDue.getYear(), editDue.getMonthValue() - 1, editDue.getDayOfMonth())
                .show();
    }
    private void dueControls() {
        var line = w.row();
        var date = w.column();
        var time = w.column();
        date.addView(w.text("Due date", 14, w.muted, true));
        time.addView(w.text("Time", 14, w.muted, true));
        var dateButton = w.button(editDue.format(DateTimeFormatter.ofPattern("d MMM yyyy")), false,
                () -> new DatePickerDialog(activity, (v, y, m, d) -> {
                    editDue = LocalDateTime.of(LocalDate.of(y, m + 1, d), editDue.toLocalTime());
                    draw();
                }, editDue.getYear(), editDue.getMonthValue() - 1, editDue.getDayOfMonth()).show());
        var timeButton = w.button(editDue.format(DateTimeFormatter.ofPattern("h:mm a")), false,
                () -> new TimePickerDialog(activity, (v, h, m) -> {
                    editDue = editDue.withHour(h).withMinute(m);
                    draw();
                }, editDue.getHour(), editDue.getMinute(), android.text.format.DateFormat.is24HourFormat(activity)).show());
        w.add(date, dateButton, 6);
        w.add(time, timeButton, 6);
        line.addView(date, w.grow());
        var params = w.grow();
        params.setMarginStart(w.dp(12));
        line.addView(time, params);
        add(line, 16);
    }

    private void taskEdit() {
        if (busy) {
            title("Saving task…");
            var progress = new ProgressBar(activity);
            progress.setContentDescription("Saving task");
            add(progress, 12);
            return;
        }
        if (editTask != null && editingTaskDetails) {
            boolean own = ownTask(editTask);
            title(own ? "Edit task" : "Reschedule task");
            if (own) input("Task title", taskTitle, false, 250, text -> taskTitle = text);
            else hint(s(editTask, "title"));
            if (own) action("Task type · " + ("outreach".equals(taskKind) ? "Outreach" : "Administrative"), false, () ->
                    new AlertDialog.Builder(activity).setTitle("Task type").setItems(new String[]{"Outreach", "Administrative"},
                            (dialog, index) -> { taskKind = index == 0 ? "outreach" : "administrative"; draw(); }).show());
            action("Due " + editDue.format(DateTimeFormatter.ofPattern("MMM d, yyyy · h:mm a", Locale.getDefault())),
                    false, this::chooseTime);
            boolean rescheduled = !editDue.equals(originalDue);
            if (rescheduled) input("Reschedule comment", taskNote, true, 500, text -> taskNote = text);
            action("Save changes", true, () -> {
                JSONObject body = obj("expectedVersion", editTask.optInt("version"));
                if (own && !taskTitle.trim().equals(s(editTask, "title"))) {
                    if (taskTitle.trim().isEmpty()) { toast("Enter a task title."); return; }
                    put(body, "title", taskTitle.trim());
                }
                if (own && !taskKind.equals(s(editTask, "kind"))) put(body,"kind",taskKind);
                if (rescheduled) {
                    if (taskNote.trim().isEmpty()) { toast("Enter a reschedule comment."); return; }
                    if (!editDue.isAfter(LocalDateTime.now())) { toast("Choose a future date and time."); return; }
                    put(body, "comment", taskNote.trim());
                    put(body, "dueAt", editDue.atZone(ZoneId.systemDefault()).toInstant().toString());
                    put(body, "timezone", ZoneId.systemDefault().getId());
                }
                if (body.length() == 1) { toast("There are no changes to save."); return; }
                submitRecord(own ? "updateTask" : "sharedTask", s(editTask, "id"), editLink, body);
            });
            return;
        }
        boolean create = editTask == null, reopen = !create && "Completed".equals(s(editTask, "state"));
        title(create             ? "New task"
                        : reopen ? "Reopen task"
                                 : "Complete task");
        hint(error);
        if (create) {
            if (taskLead != null && editLink.equals(s(taskLead, "id"))) {
                row(editLink, s(taskLead, "avatarId"), leadDisplayName(taskLead), visibleValue(taskLead, "company"),
                        editorHome == Route.DETAIL ? null : () -> chooseRecordLead(true));
            } else if (cap("leads:read")) {
                add(w.item(R.drawable.ui_leads, "Link a lead", "Optional · Private reminder by default",
                        () -> chooseRecordLead(true)), 0);
            }
            input("Task", taskTitle, false, 250, v -> taskTitle = v).setHint("What needs doing?");
        }
        else {
            hint(s(editTask, "title"));
            input("Update comment", taskNote, true, 500, v -> taskNote = v);
        }
        if ((create || reopen) && !displayZone().equals(ZoneId.systemDefault()))
            hint("Enter the due time in " + ZoneId.systemDefault().getId() + ".");
        if (create || reopen) dueControls();
        action(create            ? "Create task"
                        : reopen ? "Reopen"
                                 : "Mark completed",
                true, () -> {
                    if (create && taskTitle.trim().isEmpty()) {
                        toast("Enter a task title.");
                        return;
                    }
                    if (!create && taskNote.trim().isEmpty()) {
                        toast("Enter a short update.");
                        return;
                    }
                    if ((create || reopen) && !editDue.isAfter(LocalDateTime.now())) {
                        toast("Choose a future date and time.");
                        return;
                    }
                    JSONObject body = create
                            ? obj("title", taskTitle.trim(), "kind",
                                      editLink.isEmpty() ? "administrative" : "outreach")
                            : obj("expectedVersion", editTask.optInt("version"), "state",
                                      reopen ? "Pending" : "Completed", "comment", taskNote.trim());
                    if (create && !editLink.isEmpty())
                        put(body, "leadId", editLink);
                    if (create || reopen) {
                        put(body, "dueAt", editDue.atZone(ZoneId.systemDefault()).toInstant().toString());
                        put(body, "timezone", ZoneId.systemDefault().getId());
                    }
                    submitRecord(create                                 ? "createTask"
                                    : ownTask(editTask) ? "updateTask"
                                                                        : "sharedTask",
                            s(editTask, "id"), editLink, body);
                });
    }
    private static void put(JSONObject o, String k, Object v) {
        try {
            o.put(k, v);
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
    }
    private void confirmWrite(String key, ProductAnalytics.Completion completion) {
        invalidateDashboard();
        // Only the callback that consumes this pending receipt can report a successful write.
        try {
            if (!key.equals(new JSONObject(pending()).getString("key"))) return;
        } catch (JSONException e) {
            return;
        }
        if (writes.edit().remove(scope()).commit() && completion != null) completion.success();
    }

    private Event recordEvent(String op, JSONObject body) {
        return switch (op) {
            case "createLead" -> Event.LEAD_CREATED;
            case "updateLead" -> Event.LEAD_UPDATED;
            case "createTask" -> Event.TASK_CREATED;
            case "deleteTask" -> Event.TASK_DELETED;
            case "updateTask", "sharedTask" -> switch (s(body, "state")) {
                case "Completed" -> Event.TASK_COMPLETED;
                case "Pending" -> Event.TASK_REOPENED;
                default -> Event.TASK_UPDATED;
            };
            default -> null;
        };
    }

    private void submitRecord(String op, String id, String parent, JSONObject body) {
        if (!pending().isEmpty()) {
            restorePending();
            return;
        }
        JSONObject pending = obj("op", op, "id", id, "lead", parent, "key", UUID.randomUUID().toString(),
                "body", body, "issued", System.currentTimeMillis());
        if (!writes.edit().putString(scope(), pending.toString()).commit()) {
            toast("Could not prepare the request. Check device storage.");
            return;
        }
        sendRecord(pending);
    }
    private void sendRecord(JSONObject receipt) {
        if (busy)
            return;
        int originTab = tab;
        boolean fromCompany = route == Route.LEAD_EDIT && (editorHome == Route.COMPANY_LEADS
                || (editorHome == Route.DETAIL && detailReturn == Route.COMPANY_LEADS));
        String op = s(receipt, "op"), id = s(receipt, "id"), parent = s(receipt, "lead"),
               key = s(receipt, "key");
        JSONObject body = receipt.optJSONObject("body");
        boolean inlineEdit = "updateLead".equals(op) && body != null && (body.has("avatarId") || body.has("stage"))
                && route == Route.DETAIL && id.equals(leadId);
        boolean taskSheet = route == Route.TASK_EDIT && op.endsWith("Task");
        busy = true;
        if (!inlineEdit && !taskSheet) {
            tab = 2;
            route = Route.ROOT;
        }
        draw();
        Event saved = recordEvent(op, body);
        ProductAnalytics.Completion completion = saved == null ? null : ProductAnalytics.begin(saved, host.isDemo());
        host.action(op.endsWith("Lead")             ? "SAVE_LEAD"
                        : "createTask".equals(op) ? "CREATE_TASK"
                                                    : "UPDATE_TASK");
        Result<JSONObject> response = result(
                value
                -> {
                    busy = false;
                    confirmWrite(key, completion);
                    tasks.reset();
                    leads.reset();
                    choices.reset();
                    toast("Saved");
                    error = "";
                    if (op.endsWith("Lead")) {
                        companies.reset();
                        companyMembers.reset();
                        if (inlineEdit && body.has("avatarId") && id.equals(s(value, "id")) && value.has("avatarId")
                                && value.optInt("version") > body.optInt("expectedVersion")) {
                            lead = value;
                            timeline.reset();
                            draw();
                            ensureLeadPanel();
                            return;
                        }
                        if (inlineEdit) {
                            openLead(id, leadPanel);
                            return;
                        }
                        if (fromCompany) route = Route.COMPANY_LEADS;
                        tab = 1;
                        openLead(s(value, "id").isEmpty() ? id : s(value, "id"));
                    } else {
                        if (editorHome == Route.DETAIL && !parent.isEmpty() && parent.equals(leadId)) {
                            tab = originTab;
                            route = Route.DETAIL;
                            openLead(parent, LeadPanel.TASKS);
                            return;
                        }
                        todayOnly = false;
                        taskCompleted = "Completed".equals(s(body, "state"));
                        tab = 3;
                        route = Route.ROOT;
                        enter();
                    }
                },
                ex -> {
                    busy = false;
                    error = message(ex);
                    if (ex.status >= 400 && ex.status < 500 && ex.status != 408 && ex.status != 429) {
                        writes.edit().remove(scope()).apply();
                        toast(error);
                        if (op.endsWith("Lead")) {
                            tab = 1;
                            if (!id.isEmpty())
                                openLead(id);
                            else {
                                editLead = null;
                                leadDraft.clear();
                                for (List<String> group : Arrays.asList(MAIN_FIELDS, EXTRA_FIELDS))
                                    for (String field : group) leadDraft.put(field, s(body, field));
                                if (formValue("stage").isEmpty()) leadDraft.put("stage", "New");
                                enquiryDate = body.has("enquiryDate")
                                        ? LocalDate.parse(s(body, "enquiryDate")) : LocalDate.now();
                                JSONObject previous = body.optJSONObject("customFields");
                                customDraft = previous == null ? new JSONObject() : previous;
                                editorHome = Route.ROOT;
                                route = Route.LEAD_EDIT;
                                fields = null;
                                fetchFields();
                                draw();
                            }
                        } else {
                            tab = 3;
                            route = Route.ROOT;
                            tasks.reset();
                            enter();
                        }
                    } else {
                        if (inlineEdit || taskSheet) {
                            tab = REVIEW;
                            route = Route.ROOT;
                        }
                        draw();
                    }
                });
        switch (op) {
            case "createLead" -> api().createLead(body, key, response);
            case "updateLead" -> api().updateLead(id, body, key, response);
            case "createTask" -> api().createTask(body, key, response);
            case "updateTask" -> api().updateTask(id, body, key, response);
            case "deleteTask" -> api().deleteTask(id, body, key, response);
            case "sharedTask" -> api().updateSharedTask(parent, id, body, key, response);
            default -> {
                busy = false;
                writes.edit().remove(scope()).apply();
                error = "This request could not be reopened.";
                draw();
            }
        }
    }
}
