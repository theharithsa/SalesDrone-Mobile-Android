package com.salesdrone.app.ui;

import static com.salesdrone.app.ui.NativeWorkspace.*;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.salesdrone.app.data.ApiError;
import com.salesdrone.app.data.Result;

import org.json.JSONObject;

import java.text.NumberFormat;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** A dashboard snapshot and its optional briefing, scoped to one verified workspace. */
final class WorkspaceInsights {
    private final Widgets w;
    private final JSONObject snapshot;
    private final boolean demo, intelligence;
    private final Consumer<Result<JSONObject>> request;
    private final BiConsumer<String, String> jump;
    private final NumberFormat numbers = NumberFormat.getIntegerInstance();
    private LinearLayout briefing;
    private JSONObject response;
    private boolean working, attempted;
    private String error = "";

    WorkspaceInsights(Widgets w, JSONObject snapshot, boolean demo, boolean permitted,
                      Consumer<Result<JSONObject>> request, BiConsumer<String, String> jump) {
        this.w = w;
        this.snapshot = snapshot;
        this.demo = demo;
        this.intelligence = permitted && snapshot.optBoolean("intelligenceEnabled", true);
        this.request = request;
        this.jump = jump;
    }

    boolean intelligenceEnabled() { return intelligence; }

    void summary(LinearLayout body, Runnable leads, Runnable tasks, Runnable calls) {
        var facts = obj(snapshot, "facts");
        var line = w.row();
        line.setBackground(w.surface(w.card, 19, true));
        w.pad(line, 0, 15, 0, 15);
        String[] names = {"Leads", "Open tasks", "Calls · 14 days"};
        int[] values = {obj(snapshot, "coverage").optInt("totalLeads"), facts.optInt("pendingTasks"), facts.optInt("calls14")};
        Runnable[] actions = {leads, tasks, calls};
        for (int i = 0; i < names.length; i++) {
            if (i > 0) {
                var rule = new android.view.View(w.activity);
                rule.setBackgroundColor(w.line);
                line.addView(rule, Math.max(1, w.dp(.6f)), w.dp(46));
            }
            var cell = w.column();
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setMinimumHeight(w.dp(56));
            w.clickable(cell, android.graphics.Color.TRANSPARENT, 10, false, actions[i]);
            var count = w.text(numbers.format(values[i]), 25, w.ink, true);
            count.setGravity(Gravity.CENTER);
            w.add(cell, count, 0);
            var label = w.text(names[i], w.narrow() ? 12 : 13, w.muted, false);
            label.setGravity(Gravity.CENTER);
            w.add(cell, label, 5);
            line.addView(cell, w.grow());
        }
        w.add(body, line, 4);
    }

    void render(LinearLayout body) {
        JSONObject facts = obj(snapshot, "facts"), coverage = obj(snapshot, "coverage");
        LinearLayout panel = w.column();
        panel.setBackground(w.surface(w.card, 18, true));
        w.pad(panel, 15, 14, 15, 13);
        w.add(body, panel, 6);
        boolean wide = w.activity.getResources().getConfiguration().screenWidthDp >= 720
                && w.activity.getResources().getConfiguration().fontScale * w.scale <= 1.1f;
        LinearLayout row = w.row();
        row.setGravity(Gravity.TOP);
        w.add(panel, row, 0);
        metric(row, "Visible pipeline", coverage.optInt("totalLeads"), "Within your access");
        metric(row, "Open reminders", facts.optInt("pendingTasks"), count(facts, "overdueTasks") + " overdue");
        if (!wide) {
            divider(panel);
            row = w.row();
            row.setGravity(Gravity.TOP);
            w.add(panel, row, 12);
        }
        metric(row, "Calls · 14 days", facts.optInt("calls14"), count(facts, "connected14") + " connected");
        if (intelligence)
            metric(row, "Scored leads", facts.optInt("knownScores"), count(facts, "highPriorityLeads") + " high priority");
        var days = objs(snapshot, "trend");
        if (!days.isEmpty()) {
            divider(panel);
            OutreachChart.addTo(w, panel, days);
        }
        if (coverage.optBoolean("leadsTruncated") || coverage.optBoolean("tasksTruncated")
                || coverage.optBoolean("callsTruncated")) {
            w.add(body, w.text("Some records are outside this snapshot. The pipeline total includes all visible leads.",
                    13, w.muted, false), 8);
        }
        if (intelligence) {
            briefing = w.column();
            w.add(body, briefing, 12);
            if (!demo && !attempted && "automatic".equals(s(snapshot, "insightMode"))) requestBrief();
            else renderBrief();
        }
    }

    private String count(JSONObject facts, String key) {
        return numbers.format(facts.optInt(key));
    }

    private void metric(LinearLayout line, String label, int value, String detail) {
        LinearLayout cell = w.column();
        w.pad(cell, 2, 0, 6, 0);
        cell.setScreenReaderFocusable(true);
        cell.addView(w.text(label, 14, w.muted, true));
        w.add(cell, w.text(numbers.format(value), 27, w.ink, true), 2);
        cell.addView(w.text(detail, 13, w.muted, false));
        line.addView(cell, w.grow());
    }

    private void divider(LinearLayout panel) {
        View line = new View(w.activity);
        line.setBackgroundColor(w.line);
        var params = new LinearLayout.LayoutParams(Widgets.MATCH, w.dp(1));
        params.topMargin = w.dp(12);
        panel.addView(line, params);
    }

    private void requestBrief() {
        if (working || demo || !intelligence) return;
        working = attempted = true;
        error = "";
        renderBrief();
        request.accept(new Result<>() {
            @Override public void success(JSONObject value) {
                response = value;
                working = false;
                renderBrief();
            }

            @Override public void failure(ApiError failure) {
                working = false;
                if (failure.status == 401 || failure.status == 403) response = null;
                error = failure.getMessage() == null ? "Insights are unavailable right now." : failure.getMessage();
                renderBrief();
            }
        });
    }

    static JSONObject readyBrief(JSONObject response) {
        if (response == null || !"Ready".equals(s(response, "status"))) return null;
        return response.optJSONObject("brief");
    }

    private void renderBrief() {
        briefing.removeAllViews();
        JSONObject facts = obj(snapshot, "facts");
        JSONObject brief = readyBrief(response);
        LinearLayout block = w.column();
        block.setBackground(w.surface(w.pale, 16, false));
        w.pad(block, 16, 14, 16, 12);
        w.add(briefing, block, 0);
        String title = brief == null ? "What needs attention" : s(brief, "headline");
        String summary = brief == null
                ? count(facts, "overdueTasks") + " overdue · " + count(facts, "unscoredLeads") + " leads awaiting qualification"
                : s(brief, "summary");
        TextView heading = w.text(title, 17, w.ink, true);
        heading.setAccessibilityHeading(true);
        block.addView(heading);
        w.add(block, w.text(summary, 15, w.ink, false), 5);
        String time = asOf(brief == null ? snapshot : response);
        if (!time.isEmpty()) w.add(block, w.text(time, 12, w.muted, false), 6);
        if (demo) return;
        String message = "";
        if (working) message = "Preparing insights…";
        else if (!error.isEmpty()) message = error;
        else if ("Processing".equals(s(response, "status"))) message = "Insights are being prepared. Try again shortly.";
        else if (response != null && brief == null) message = "Insights are unavailable right now.";
        if (!message.isEmpty()) {
            TextView status = w.text(message, 14, w.ink, false);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            w.add(block, status, 8);
        }
        if (!working && (!"automatic".equals(s(snapshot, "insightMode")) || !message.isEmpty())) {
            String label = !message.isEmpty() ? "Retry insights" : brief == null ? "Get insights" : "Refresh insights";
            w.add(block, w.button(label, false, this::requestBrief), 10);
        }
        for (JSONObject insight : objs(brief, "insights")) {
            w.add(briefing, w.text(s(insight, "title"), 16, w.ink, true), 14);
            w.add(briefing, w.text(s(insight, "detail"), 15, w.muted, false), 4);
            LinearLayout actions = w.row();
            source(actions, insight, "taskIds", "Open reminder", "task");
            source(actions, insight, "leadIds", "View lead", "lead");
            if (actions.getChildCount() > 0) w.add(briefing, actions, 8);
        }
    }

    private String asOf(JSONObject data) {
        try {
            ZoneId zone = ZoneId.of(snapshot.optString("timezone", ZoneId.systemDefault().getId()));
            return "As of " + DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.getDefault())
                    .withZone(zone).format(Instant.parse(s(data, "asOf")));
        } catch (DateTimeException ignored) {
            return "";
        }
    }

    private void source(LinearLayout actions, JSONObject insight, String key, String label, String action) {
        var ids = strings(insight, key);
        if (ids.isEmpty() || ids.get(0).isBlank()) return;
        var params = w.grow();
        if (actions.getChildCount() > 0) params.setMarginStart(w.dp(8));
        actions.addView(w.button(label, false, () -> jump.accept(action, ids.get(0))), params);
    }
}
