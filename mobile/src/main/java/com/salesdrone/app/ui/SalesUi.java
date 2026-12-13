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
        void openLeadTool(String lead, String section, boolean dark);
        void dial(String phone, String leadId);
        boolean enterpriseCalls();
        void importCall(String leadId, String phone);
    }

    private enum Route { SIGN, ROOT, TOOLS, INBOX, COMPANIES, COMPANY_LEADS, DETAIL, FORM, PICK, WORKSPACE, LEAD_EDIT, TASK_EDIT }
    private static final String[] TABS = {"Today", "Leads", "Review", "Tasks"};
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
    private final WelcomeScreen welcome;
    private final WorkspaceSettings workspaceSettings;
    private final SharedPreferences writes;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final int[] offsets = new int[4];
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
        INFO("Overview", null), ACTIVITY("Activity", WorkspaceApi.LeadCollection.ACTIVITY),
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
        String kind, notes = "", outcome = "", leadId = "", leadName = "", message = "", key = "",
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
        shell = new NativeShell(w, this::selectTab);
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
        tab = Math.max(0, Math.min(3, b.getInt("sales-tab", 0)));
        int[] a = b.getIntArray("sales-scroll");
        if (a != null && a.length == 4)
            System.arraycopy(a, 0, offsets, 0, 4);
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
        editLead = editTask = null;
        taskTitle = taskNote = "";
        leadDraft.clear();
        customDraft = new JSONObject();
        score = null;
        scoreError = "";
        leadPages.clear();
        draft = null;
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
            if ((tab == 0 || tab == 3) && !tasks.loaded)
                loadTasks(false);
            if ((tab == 0 || tab == 1) && !leads.loaded && cap("leads:read"))
                loadLeads(false, false);
        }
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
                route = Route.FORM;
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
            case WORKSPACE -> workspaceDepth() > 0 ? "Settings" : workspaceReturn == Route.DETAIL ? "Lead" : TABS[tab];
            default -> null;
        };
        boolean showAvatar = route == Route.ROOT || route == Route.DETAIL;
        shell.begin(motion(), previous, showAvatar ? avatar : null, this::back, () -> {
            rememberOffset();
            workspaceSettings.reset();
            workspaceReturn = route;
            route = Route.WORKSPACE;
            host.action("OPEN_WORKSPACE");
            draw();
        });
        host.appearance(w.dark);
        switch (route) {
            case SIGN -> signScreen();
            case ROOT -> {
                switch (tab) {
                    case 0 -> today();
                    case 1 -> leadList(false);
                    case 2 -> review();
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
        shell.nav(route == Route.ROOT || route == Route.DETAIL || route == Route.WORKSPACE ? tab : -1);
        if (route == Route.ROOT) {
            ScrollView target = shell.scroll;
            int offset = offsets[tab];
            target.post(() -> target.scrollTo(0, offset));
        }
        reportVisibleScreen();
    }
    private void reportVisibleScreen() {
        if (!foreground || busy || !host.diagnosticsEnabled()) return;
        Screen screen = switch (route) {
            case SIGN -> invitation == null ? Screen.SIGN_IN : Screen.INVITATION;
            case ROOT -> switch (tab) {
                case 0 -> Screen.TODAY;
                case 1 -> Screen.LEADS;
                case 2 -> Screen.REVIEW;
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
        add(w.heading(text), 0);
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
        add(w.button(name, primary, r), 10);
    }
    private void toast(String text) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
    }
    private void row(String label, String sub, Runnable click) {
        LinearLayout box = w.column();
        w.pad(box, 4, 10, 4, 10);
        box.setMinimumHeight(w.dp(54));
        box.setGravity(Gravity.CENTER_VERTICAL);
        if (click != null)
            w.clickable(box, w.paper, 8, false, click);
        box.addView(w.text(label, 16, w.ink, true));
        if (!sub.isEmpty())
            box.addView(w.text(sub, 13, w.muted, false));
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
                (c, r) -> api().leads(effectiveSearchField(picker), picker ? find : query, c, r), () -> {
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

    private void toolDirectory() {
        title("Workspace tools");
        toolRow(WorkspaceTool.DASHBOARD, "Pipeline, workload and sales trends");
        toolRow(WorkspaceTool.WORKSHEET, "Filter leads, edit a batch or export a report");
        toolRow(WorkspaceTool.TEAM, "Rep workloads and recent activity");
        toolRow(WorkspaceTool.HYGIENE, "Find missing details and shared contacts");
        toolRow(WorkspaceTool.ASSISTANT, "Ask questions about your leads");
        toolRow(WorkspaceTool.EMAIL, "Read and reply to lead conversations");
        toolRow(WorkspaceTool.IMPORTS, "Map a spreadsheet and review import results");
    }

    private void toolRow(WorkspaceTool tool, String description) {
        if (tool.available(profile, host.isDemo()))
            row(tool.title, description, () -> host.openTool(tool, w.dark));
    }

    public void returnedFromTool(String action, String id) {
        lastReportedScreen = null;
        if (profile == null) return;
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
        TextView heading = w.text("Workspace insights", 20, w.ink, true);
        heading.setAccessibilityHeading(true);
        header.addView(heading, w.grow());
        if (dashboard != null && dashboardLoading) {
            header.addView(new ProgressBar(activity), w.dp(24), w.dp(24));
        } else if (dashboard != null && dashboardError.isEmpty()) {
            TextView refresh = w.text("Refresh", 14, w.blue, true);
            refresh.setGravity(Gravity.CENTER);
            refresh.setMinimumHeight(w.dp(48));
            w.pad(refresh, 8, 0, 4, 0);
            w.clickable(refresh, w.paper, 12, false, () -> {
                if (liveWorkspace()) {
                    api().invalidateReads();
                    refreshVisible();
                } else loadDashboard();
            });
            header.addView(refresh);
        }
        add(header, 8);
        if (!dashboardError.isEmpty()) {
            hint(dashboardError);
            action("Retry dashboard", false, this::loadDashboard);
        } else if (dashboard == null) hint("Loading workspace insights…");
        if (dashboard != null) {
            dashboard.render(shell.body);
            action("View full dashboard", false, () -> {
                rememberOffset();
                host.openTool(WorkspaceTool.DASHBOARD, w.dark);
            });
        }
    }

    private void today() {
        eyebrow(LocalDate.now(displayZone()).format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())));
        title("Today");
        if (host.isReview()) hint("Review workspace · Fictional records on this device");
        if (cap("leads:read")) workspaceInsights();
        ArrayList<JSONObject> open = new ArrayList<>();
        for (JSONObject t : tasks.items)
            if ("Pending".equals(s(t, "state")))
                open.add(t);
        open.sort(Comparator.comparing(t -> s(t, "dueAt")));
        JSONObject next = null;
        for (JSONObject t : open)
            if ("outreach".equals(s(t, "kind")) && !s(t, "leadId").isEmpty()) {
                next = t;
                break;
            }
        if (next != null) {
            final JSONObject callback = next;
            FrameLayout tile = new FrameLayout(activity);
            w.clickable(tile, Widgets.color("#c7dcfa"), 20, false, () -> openLead(s(callback, "leadId")));
            tile.setClipToOutline(true);
            ImageView phone = new ImageView(activity);
            phone.setImageResource(R.drawable.ui_callback);
            phone.setScaleType(ImageView.ScaleType.FIT_END);
            int artWidth = Math.min(300,
                    Math.round((activity.getResources().getConfiguration().screenWidthDp - 40) * .72f));
            FrameLayout.LayoutParams photo =
                    new FrameLayout.LayoutParams(w.dp(artWidth), w.dp(90), Gravity.RIGHT | Gravity.TOP);
            tile.addView(phone, photo);
            LinearLayout copy = w.column();
            w.pad(copy, 16, 16, 12, 14);
            copy.addView(w.text("NEXT CALLBACK", 11, Widgets.color("#264668"), true));
            String when = s(callback, "dueAt");
            try {
                ZonedDateTime z = OffsetDateTime.parse(when).atZoneSameInstant(displayZone());
                when = z.format(DateTimeFormatter.ofPattern(
                        z.toLocalDate().equals(LocalDate.now(displayZone())) ? "h:mm a" : "MMM d · h:mm a",
                        Locale.getDefault()));
            } catch (Exception ignored) {
            }
            TextView whenText = w.text(when, 25, Widgets.color("#163b67"), true);
            w.pad(whenText, 0, 4, 0, 10);
            copy.addView(whenText);
            JSONObject person = callback.optJSONObject("lead");
            copy.addView(w.text(leadDisplayName(person), 17, Widgets.color("#163b67"), true));
            String company = visibleValue(person, "company");
            if (!company.isEmpty())
                copy.addView(w.text(company, 13, Widgets.color("#264668"), false));
            tile.addView(copy);
            add(tile, 12);
        }
        LinearLayout reviewCard = w.row();
        w.clickable(reviewCard, Widgets.color("#193f70"), 16, false, () -> selectTab(2));
        w.pad(reviewCard, 14, 12, 14, 12);
        reviewCard.addView(w.icon(R.drawable.ui_review, Color.WHITE), w.dp(24), w.dp(24));
        LinearLayout summary = w.column();
        w.pad(summary, 12, 0, 6, 0);
        summary.addView(w.text("Review activity", 16, Color.WHITE, true));
        summary.addView(
                w.text(shared.isEmpty() ? "Calls and shared messages" : "1 message waiting for review", 13,
                        Widgets.color("#d7e6fb"), false));
        reviewCard.addView(summary, w.grow());
        reviewCard.addView(w.icon(R.drawable.ui_arrow, Color.WHITE), w.dp(20), w.dp(20));
        add(reviewCard, 12);
        if (cap("leads:read"))
            action("Notifications", false, () -> {
                rememberOffset();
                route = Route.INBOX;
                updatingNotification = false;
                inbox.reset();
                loadInbox(false);
            });
        action("Workspace tools", false, () -> { rememberOffset(); route = Route.TOOLS; draw(); });
        section("Agenda");
        if (open.isEmpty() && tasks.loaded && tasks.error.isEmpty())
            hint("No pending tasks on this page.");
        int n = 0;
        for (JSONObject t : open) {
            if (n++ == 4)
                break;
            row(s(t, "title"), date(s(t, "dueAt"), true), () -> taskActions(t));
        }
        if (!tasks.error.isEmpty()) {
            hint(tasks.error);
            action("Retry agenda", false, () -> loadTasks(false));
        }
        if (tasks.loading)
            hint("Loading tasks…");
        else
            action("View tasks", false, () -> selectTab(3));
        if (cap("leads:read")) {
            section("Leads");
            if (!query.isEmpty())
                hint("Current search: " + query);
            for (int i = 0; i < Math.min(3, leads.items.size()); i++) leadRow(leads.items.get(i), false);
            if (leads.items.isEmpty() && !leads.loading)
                hint(leads.error.isEmpty() ? "No leads on this page." : leads.error);
            action("View leads", false, () -> selectTab(1));
        }
    }
    private void leadRow(JSONObject l, boolean picker) {
        row(leadDisplayName(l), join(visibleValue(l, "company"), visibleValue(l, "stage")),
                () -> {
                    if (picker) {
                        Draft d = draft;
                        if (d != null) {
                            route = Route.FORM;
                            assignLead(d, s(l, "id"));
                        }
                    } else
                        openLead(s(l, "id"));
                });
    }
    private String effectiveSearchField(boolean picker) {
        String key = picker ? "name" : searchField;
        return LeadFields.visible(fields, key) ? key : "all";
    }

    private String searchFieldLabel(String key) {
        return "all".equals(key) ? "All fields" : LeadFields.label(fields, key);
    }

    private void leadList(boolean picker) {
        title(picker ? "Choose lead" : "Leads");
        if (!cap("leads:read")) {
            hint("Your role cannot read leads.");
            return;
        }
        if (fields == null) {
            if (fieldsLoading) hint("Loading workspace fields…");
            else action("Retry workspace fields", false, () -> { fetchFields(); draw(); });
            return;
        }
        if (!picker) {
            LinearLayout actions = w.row();
            if (cap("leads:create"))
                actions.addView(w.button("Add lead", true, () -> openLeadEdit(null)), w.grow());
            LinearLayout.LayoutParams params = w.grow();
            if (actions.getChildCount() > 0) params.setMarginStart(w.dp(8));
            actions.addView(w.button("Companies", false, this::openCompanies), params);
            add(actions, 12);
        }
        LinearLayout search = w.row();
        EditText field = w.input(picker ? find : query, false);
        String searchKey = effectiveSearchField(picker);
        field.setHint("all".equals(searchKey) ? "Search all fields" : "Search by " + searchFieldLabel(searchKey).toLowerCase(Locale.getDefault()));
        field.setContentDescription(field.getHint());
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
        Button go = w.button("Search", false, submit);
        search.addView(go);
        add(search, 12);
        if (!picker) {
            List<String> keys = new ArrayList<>();
            for (String key : Arrays.asList("name", "company", "phone", "email", "location", "zone"))
                if (LeadFields.visible(fields, key)) keys.add(key);
            keys.add("all");
            String[] labels = keys.stream().map(this::searchFieldLabel).toArray(String[]::new);
            action("Search field · " + searchFieldLabel(searchKey), false,
                    () -> new AlertDialog.Builder(activity).setTitle("Search leads by").setItems(labels, (dialog, index) -> {
                        searchField = keys.get(index);
                        leads.reset();
                        query = "";
                        loadLeads(false, false);
                    }).show());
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

    private void openLead(String id) { openLead(id, LeadPanel.INFO); }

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
        for (Page list : new Page[] {leads, choices, tasks, companies, companyMembers}) list.reset();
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
            if (route == Route.DETAIL && panel == leadPanel) draw();
        });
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
            if (route == Route.DETAIL && leadPanel == LeadPanel.SCORE) draw();
        }, ex -> {
            if (detailStamp != stamp) return;
            scoreLoading = false;
            score = null;
            scoreError = message(ex);
            if (accessDenied(ex.status) && !"INTELLIGENCE_DISABLED".equals(ex.code)) {
                recheckLead(LeadPanel.SCORE);
                return;
            }
            if (route == Route.DETAIL && leadPanel == LeadPanel.SCORE) draw();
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
        title(leadDisplayName(lead));
        hint(join(visibleValue(lead, "jobTitle"), visibleValue(lead, "company")));
        if (LeadFields.visible(fields, "phone")) hint(s(lead, "phone"));
        if (fields != null) {
            for (String key : LeadFields.strings(fields.optJSONArray("headerFields"))) {
                if (!LeadFields.visible(fields, key) || Arrays.asList("name", "phone", "company").contains(key)) continue;
                String value = leadFieldValue(key);
                if (!value.isEmpty()) hint(LeadFields.label(fields, key) + " · " + value);
            }
        }
        if (!callable(lead))
            hint(lead.optBoolean("doNotContact") ? join("Do not contact", s(lead, "suppressionReason"))
                    : lead.optBoolean("archived") ? "Archived lead" : "Contact details need review");

        if (!lead.optBoolean("archived")) leadActions();
        HorizontalScrollView strip = new HorizontalScrollView(activity);
        LinearLayout tabs = w.row();
        strip.setHorizontalScrollBarEnabled(false);
        strip.addView(tabs);
        for (LeadPanel panel : LeadPanel.values()) {
            if (panel == LeadPanel.SCORE && !canReadScore()) continue;
            boolean selected = panel == leadPanel;
            Button tabButton = w.button(panel.label, selected, () -> {
                leadPanel = panel;
                draw();
                ensureLeadPanel();
            });
            tabButton.setSelected(selected);
            tabButton.setContentDescription("Lead " + panel.label.toLowerCase(Locale.ROOT));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(Widgets.WRAP, Widgets.WRAP);
            params.setMarginEnd(w.dp(6));
            tabs.addView(tabButton, params);
            if (selected) tabButton.post(() -> strip.scrollTo(
                    tabButton.getLeft() - (strip.getWidth() - tabButton.getWidth()) / 2, 0));
        }
        add(strip, 16);
        if (leadPanel == LeadPanel.INFO) { leadOverview(); return; }
        if (leadPanel == LeadPanel.SCORE) { showLeadScore(); return; }

        Page page = leadPages.computeIfAbsent(leadPanel, ignored -> new Page());
        section(leadPanel == LeadPanel.ACTIVITY ? "Activity timeline" : leadPanel.label);
        if (leadPanel == LeadPanel.ACTIVITY) {
            if (!host.isDemo()) action("Activity & reminders", false, () -> host.openLeadTool(leadId, "timeline", w.dark));
            action("Show · " + activityFilter, false, () -> {
                String[] filters = {"All", "Comments", "Calls", "Review"};
                new AlertDialog.Builder(activity).setTitle("Show activity").setItems(filters, (dialog, i) -> {
                    activityFilter = filters[i];
                    draw();
                }).show();
            });
        }
        int shown = 0;
        for (JSONObject item : page.items) {
            if (leadPanel == LeadPanel.ACTIVITY) {
                String type = s(item, "type");
                if ("Comments".equals(activityFilter) && !"note".equals(type)
                        || "Calls".equals(activityFilter) && !"call".equals(type)) continue;
                JSONObject reminder = item.optJSONObject("autoReminder");
                if ("Review".equals(activityFilter) && !Arrays.asList("Pending", "Failed", "NeedsReview").contains(s(reminder, "status"))) continue;
                String label = "call".equals(type) ? join("Call", s(item, "outcome"))
                        : "note".equals(type) ? "Comment added" : "Lead updated";
                String at = item.optBoolean("imported") ? "Imported" : date(s(item, "createdAt"), true);
                row(label, join(s(item, "notes"), s(item, "disposition"), s(reminder, "status"), s(reminder, "message"), at), null);
            } else if (leadPanel == LeadPanel.TASKS) {
                row(s(item, "title"), join(date(s(item, "dueAt"), true), s(item, "state"),
                        s(item.optJSONObject("responsible"), "name")), () -> taskActions(item));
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

    private void leadActions() {
        LinearLayout actions = w.row();
        LinkedHashMap<String, Runnable> more = new LinkedHashMap<>();
        if (cap("activities:write")) {
            actions.addView(w.button("Add comment", true, () -> launchDraft(new Draft("note"), leadId, Route.DETAIL)), w.grow());
            if (callable(lead)) {
                more.put("Log call", () -> { host.action("LOG_CALL"); launchDraft(new Draft("call"), leadId, Route.DETAIL); });
                String phone = visibleValue(lead, "phone");
                if (!phone.isEmpty()) {
                    more.put("Call lead", () -> { host.action("DIAL"); host.dial(phone, leadId); });
                    if (host.enterpriseCalls()) more.put("Import call details", () -> host.importCall(leadId, phone));
                }
            }
        }
        if (cap("leads:edit")) more.put("Edit lead", () -> openLeadEdit(lead));
        if (cap("tasks:write")) more.put("Schedule task", () -> openTaskEdit(leadId));
        if (!more.isEmpty()) {
            String[] labels = more.keySet().toArray(new String[0]);
            LinearLayout.LayoutParams params = w.grow();
            if (actions.getChildCount() > 0) params.setMarginStart(w.dp(8));
            actions.addView(w.button("Lead actions", false, () -> new AlertDialog.Builder(activity)
                    .setTitle("Lead actions").setItems(labels, (dialog, index) -> more.get(labels[index]).run()).show()), params);
        }
        if (actions.getChildCount() > 0) add(actions, 12);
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
        if (!host.isDemo() && !lead.optBoolean("archived") && cap("leads:edit"))
            action("Manage lead", false, () -> host.openLeadTool(leadId, "manage", w.dark));

        if (fields == null) {
            hint(fieldsLoading ? "Loading workspace fields…" : error);
            if (!fieldsLoading) action("Retry workspace fields", false, () -> { fetchFields(); draw(); });
            return;
        }
        for (List<String> group : Arrays.asList(LeadFields.CONTACT, LeadFields.ENQUIRY)) {
            boolean started = false;
            for (String key : LeadFields.ordered(fields, group)) {
                if (!LeadFields.visible(fields, key)) continue;
                String value = leadFieldValue(key);
                if (value.isEmpty()) continue;
                if (!started) { section(group == LeadFields.CONTACT ? "Contact" : "Enquiry"); started = true; }
                if (key.endsWith("At")) value = date(value, true);
                row(LeadFields.label(fields, key), value, null);
            }
        }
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
        title(call ? "Log call" : d.sourceShared ? "Review message" : "Add comment");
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
        if (!d.leadId.isEmpty())
            row("Lead", LeadFields.visible(fields, "name") ? d.leadName : "", null);
        action("Choose lead", false, () -> {
            route = Route.PICK;
            find = "";
            choices.reset();
            draw();
            loadLeads(true, false);
        });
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
        input(call ? "Call notes" : "Comment", d.notes, true, 4000, value -> d.notes = value);
        action(call ? "Save call" : "Save comment", true, () -> {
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
        title("Tasks");
        if (cap("tasks:write"))
            action("New reminder", false, () -> openTaskEdit(""));
        LinearLayout filters = w.row();
        for (boolean completed : new boolean[] {false, true}) {
            Button b = w.button(completed ? "Completed" : "Open", completed == taskCompleted, () -> {
                taskCompleted = completed;
                offsets[3] = 0;
                draw();
            });
            // Include the intrinsic label width so the longer status name can grow at large font scales.
            filters.addView(b, new LinearLayout.LayoutParams(Widgets.WRAP, Widgets.WRAP, 1));
        }
        add(filters, 12);
        int count = 0;
        for (JSONObject t : tasks.items) {
            if (!(taskCompleted ? "Completed" : "Pending").equals(s(t, "state")))
                continue;
            count++;
            JSONObject person = t.optJSONObject("lead");
            row(s(t, "title"),
                    join(date(s(t, "dueAt"), true),
                            person == null ? "Private reminder" : leadDisplayName(person)),
                    () -> taskActions(t));
        }
        if (count == 0 && tasks.loaded && !tasks.items.isEmpty())
            hint(taskCompleted ? "No completed tasks on this page." : "No open tasks on this page.");
        footer(tasks, "No tasks to show.", () -> loadTasks(true), () -> loadTasks(false));
    }
    private boolean ownTask(JSONObject task) {
        return task.has("canEditOwn") ? task.optBoolean("canEditOwn")
                : !s(task, "recipientUid").isEmpty() && s(task, "recipientUid").equals(s(profile.optJSONObject("identity"), "uid"));
    }

    private void taskActions(JSONObject t) {
        boolean own = ownTask(t),
                manage = own ? cap("tasks:write") : t.optBoolean("canManage") && cap("leads:edit");
        boolean completed = "Completed".equals(s(t, "state"));
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
                                             .setTitle(s(t, "title"))
                                             .setMessage(join(date(s(t, "dueAt"), true), s(t, "state")))
                                             .setNegativeButton("Close", null);
        if (manage && ("Pending".equals(s(t, "state")) || completed))
            dialog.setPositiveButton(completed ? "Reopen task" : "Complete task", (d, b) -> {
                host.action("OPEN_EDIT_TASK");
                editingTaskDetails = false;
                editTask = t;
                editLink = s(t, "leadId");
                taskNote = "";
                editDue = LocalDateTime.now().plusDays(1).withSecond(0).withNano(0);
                editorHome = route;
                route = Route.TASK_EDIT;
                error = "";
                draw();
            });
        if (!s(t, "leadId").isEmpty() && cap("leads:read"))
            dialog.setNeutralButton("Open lead", (d, b) -> openLead(s(t, "leadId")));
        AlertDialog actions = dialog.create();
        if (manage && (own || !completed)) {
            LinearLayout extra = w.column();
            w.pad(extra, 20, 4, 20, 4);
            w.add(extra, w.button(own ? "Edit task details" : "Reschedule task", false, () -> {
                actions.dismiss();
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
            }), 0);
            if (own) w.add(extra, w.button("Delete task", false, () -> {
                actions.dismiss();
                new AlertDialog.Builder(activity).setTitle("Delete this task?").setMessage(s(t, "title"))
                        .setNegativeButton("Keep task", null).setPositiveButton("Delete task", (a, b) ->
                                submitRecord("deleteTask", s(t, "id"), s(t, "leadId"),
                                        obj("expectedVersion", t.optInt("version")))).show();
            }), 4);
            actions.setView(extra);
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
    private void taskEdit() {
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
        title(create             ? editLink.isEmpty() ? "New reminder" : "Schedule task"
                        : reopen ? "Reopen task"
                                 : "Complete task");
        hint(error);
        if (create)
            input("Task title", taskTitle, false, 250, v -> taskTitle = v);
        else {
            hint(s(editTask, "title"));
            input("Update comment", taskNote, true, 500, v -> taskNote = v);
        }
        if ((create || reopen) && !displayZone().equals(ZoneId.systemDefault()))
            hint("Enter the due time in " + ZoneId.systemDefault().getId() + ".");
        if (create || reopen)
            action("Due "
                            + editDue.format(DateTimeFormatter.ofPattern(
                                    "MMM d, yyyy · h:mm a", Locale.getDefault())),
                    false, this::chooseTime);
        action(create            ? "Save task"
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
        boolean fromCompany = route == Route.LEAD_EDIT && (editorHome == Route.COMPANY_LEADS
                || (editorHome == Route.DETAIL && detailReturn == Route.COMPANY_LEADS));
        busy = true;
        tab = 2;
        route = Route.ROOT;
        draw();
        String op = s(receipt, "op"), id = s(receipt, "id"), parent = s(receipt, "lead"),
               key = s(receipt, "key");
        JSONObject body = receipt.optJSONObject("body");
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
                    toast("Saved");
                    error = "";
                    if (op.endsWith("Lead")) {
                        companies.reset();
                        companyMembers.reset();
                        if (fromCompany) route = Route.COMPANY_LEADS;
                        tab = 1;
                        openLead(s(value, "id").isEmpty() ? id : s(value, "id"));
                    } else {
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
                    } else
                        draw();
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
