package com.salesdrone.app.ui;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.net.Uri;
import android.text.*;
import android.view.*;
import android.widget.*;

import androidx.core.view.*;

import com.salesdrone.app.R;
import com.salesdrone.app.WorkspaceToolActivity;

import org.json.*;

import java.util.*;
import java.util.function.*;

/** Navigation and shared Android controls used by the workspace screens. */
public final class NativeWorkspace {
    final WorkspaceToolActivity host;
    final Widgets w;
    final LinearLayout root, content, bar;
    final ScrollView scroll;
    final ProgressBar progress;
    final TextView crumb;
    private final ArrayDeque<Runnable> pages = new ArrayDeque<>();
    private boolean writing, dirty, deferredRefresh;
    private int page, travel;
    private final ArrayDeque<Integer> offsets = new ArrayDeque<>();
    private int restoreY;
    private final Map<String, String> pendingKeys = new HashMap<>();
    private final WorkspaceReports reports;
    private final WorkspaceAdmin admin;
    private final LeadOperations leads;
    private final WorkspaceMail mail;
    private final WorkspaceImports imports;
    private final WorkspaceResearch research;

    public NativeWorkspace(WorkspaceToolActivity activity) {
        host = activity;
        w = new Widgets(activity);
        w.theme(host.dark);
        root = w.column();
        root.setBackgroundColor(w.paper);
        root.setFocusableInTouchMode(true);
        root.setFilterTouchesWhenObscured(true);
        root.setSaveFromParentEnabled(false);
        ViewCompat.setOnApplyWindowInsetsListener(
                root,
                (v, insets) -> {
                    var b =
                            insets.getInsets(
                                    WindowInsetsCompat.Type.systemBars()
                                            | WindowInsetsCompat.Type.displayCutout()
                                            | WindowInsetsCompat.Type.ime());
                    v.setPadding(b.left, b.top, b.right, b.bottom);
                    return insets;
                });
        bar = w.row();
        w.pad(bar, 12, 3, 18, 3);
        var back = w.icon(R.drawable.ui_back, w.blue);
        back.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        back.setContentDescription("Back");
        w.pad(back, 13, 13, 13, 13);
        w.clickable(back, w.paper, 24, false, this::back);
        bar.addView(back, w.dp(48), w.dp(48));
        crumb = w.text("", 15, w.muted, false);
        w.pad(crumb, 8, 0, 0, 0);
        bar.addView(crumb, w.grow());
        root.addView(bar);
        progress = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setContentDescription("Loading");
        root.addView(progress, -1, w.dp(3));
        scroll = new ScrollView(host);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        content = w.column();
        content.setFocusableInTouchMode(true);
        w.pad(content, 22, 4, 22, 32);
        scroll.addView(content);
        root.addView(scroll, -1, -1);
        host.setContentView(root);
        reports = new WorkspaceReports(this);
        admin = new WorkspaceAdmin(this);
        leads = new LeadOperations(this);
        mail = new WorkspaceMail(this);
        imports = new WorkspaceImports(this);
        research = new WorkspaceResearch(this);
        crumb.setText(host.isReview() ? "Review workspace" : host.demo ? "Demo workspace" : "SalesDrone");
    }

    public void resumeVerified() {
        cover(false);
        if (deferredRefresh) {
            deferredRefresh = false;
            refresh();
        }
    }

    public void cover(boolean hide) {
        scroll.setVisibility(hide ? View.INVISIBLE : View.VISIBLE);
        progress.setVisibility(hide ? View.VISIBLE : View.INVISIBLE);
    }

    public void accessError(String message) {
        pages.clear();
        offsets.clear();
        cover(false);
        show("Workspace access");
        detail(message);
        action("Try again", host::verify);
    }

    public void open() {
        w.theme(host.dark);
        w.preferences(obj(host.profile, "preferences"));
        pages.clear();
        offsets.clear();
        push(
                () -> {
                    switch (host.tool) {
                        case WORKSHEET -> reports.worksheet();
                        case DASHBOARD -> reports.dashboard();
                        case TEAM -> reports.team();
                        case LEAD_TOOLS -> leads.open();
                        case IMPORTS -> imports.home();
                        case EMAIL -> mail.open();
                        case HYGIENE -> research.hygiene();
                        case ASSISTANT -> research.assistant();
                        default -> admin.open();
                    }
                });
    }

    void resetTo(Runnable render) {
        pages.clear();
        offsets.clear();
        push(render);
    }

    void push(Runnable render) {
        if (!pages.isEmpty()) offsets.push(scroll.getScrollY());
        restoreY = 0;
        travel = 1;
        pages.push(render);
        render.run();
    }

    void replace(Runnable render) {
        if (!pages.isEmpty()) pages.pop();
        pages.push(render);
        restoreY = 0;
        travel = 1;
        render.run();
    }

    void poll(int delay) {
        int current = page;
        content.postDelayed(
                () -> {
                    if (page == current && host.active() && !writing && !dirty) refresh();
                },
                delay);
    }

    void refresh() {
        if (!pages.isEmpty()) pages.peek().run();
    }

    public void back() {
        if (writing) {
            notice("Finishing your request");
            return;
        }
        if (dirty) {
            confirm(
                    "Discard unsaved changes?",
                    "Your edits on this screen will be lost.",
                    "Discard",
                    () -> {
                        dirty = false;
                        pop();
                    });
        } else pop();
    }

    void pop() {
        if (pages.size() > 1) {
            pages.pop();
            restoreY = offsets.isEmpty() ? 0 : offsets.pop();
            travel = -1;
            refresh();
        } else host.finish();
    }

    void show(String title) {
        show(title, false);
    }

    void submitInBar(String action, Runnable submit) {
        var button = w.button(action, true, submit);
        w.pad(button, 20, 8, 20, 8);
        bar.addView(button);
    }

    void show(String title, boolean editing) {
        page++;
        if (bar.getChildCount() > 2) bar.removeViews(2, bar.getChildCount() - 2);
        crumb.setTextColor(editing ? w.ink : w.muted);
        dirty = false;
        content.removeAllViews();
        progress.setVisibility(View.INVISIBLE);
        if (travel != 0) scroll.scrollTo(0, 0);
        String location = host.isReview() ? "Review workspace · On this device"
                : pages.size() > 1 ? host.tool.title : (host.demo ? "Demo workspace" : "SalesDrone");
        crumb.setText(editing ? title : location);
        if (editing) {
            if (host.isReview()) detail(location);
        } else {
            var heading = w.heading(title);
            w.add(content, heading, 8);
        }
        if (travel != 0) {
            content.animate().cancel();
            if (ValueAnimator.areAnimatorsEnabled()) {
                int direction =
                        content.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                                ? -travel
                                : travel;
                content.setTranslationX(w.dp(16) * direction);
                content.setAlpha(.7f);
                content.animate()
                        .translationX(0)
                        .alpha(1f)
                        .setDuration(180)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator())
                        .start();
            } else {
                content.setTranslationX(0);
                content.setAlpha(1f);
            }
            travel = 0;
        }
        restoreScroll();
    }

    private void restoreScroll() {
        if (restoreY <= 0) return;
        int generation = page;
        scroll.post(
                () -> {
                    if (generation != page || restoreY <= 0) return;
                    scroll.scrollTo(0, restoreY);
                    if (scroll.getScrollY() >= restoreY) restoreY = 0;
                });
    }

    void section(String label) {
        var v = w.text(label, 19, w.ink, true);
        v.setAccessibilityHeading(true);
        w.add(content, v, 23);
    }

    void detail(String text) {
        if (text != null && !text.isBlank()) w.add(content, w.text(text, 15, w.muted, false), 7);
    }

    void row(String title, String subtitle, Runnable click) {
        leadRow(null, null, title, subtitle, click);
    }

    void leadRow(String leadId, String avatarId, String title, String subtitle, Runnable click) {
        LinearLayout line = w.row();
        w.pad(line, 14, 10, 12, 10);
        line.setMinimumHeight(w.dp(56));
        w.avatars.addTo(line, leadId, avatarId, 40);
        var labels = w.column();
        labels.addView(w.text(title, 16, w.ink, true));
        if (subtitle != null && !subtitle.isBlank())
            w.add(labels, w.text(subtitle, 14, w.muted, false), 3);
        line.addView(labels, w.grow());
        if (click != null) {
            line.addView(w.icon(R.drawable.ui_arrow, w.muted), w.dp(21), w.dp(21));
            w.clickable(line, w.card, 14, true, click);
        } else line.setBackground(w.surface(w.card, 14, true));
        w.add(content, line, 8);
    }

    void action(String text, Runnable click) {
        w.add(content, w.button(text, false, click), 9);
    }

    void primary(String text, Runnable click) {
        w.add(content, w.button(text, true, click), 14);
    }

    void metric(String label, int count, int max, Runnable click) {
        var box = w.column();
        w.pad(box, 12, 8, 12, 8);
        var line = w.row();
        line.addView(w.text(label, 15, w.ink, false), w.grow());
        line.addView(w.text(Integer.toString(count), 16, w.ink, true));
        box.addView(line);
        var meter = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
        meter.setMax(Math.max(max, 1));
        meter.setProgress(count);
        meter.setProgressTintList(android.content.res.ColorStateList.valueOf(w.blue));
        w.add(box, meter, 5);
        if (click != null) {
            box.setMinimumHeight(w.dp(52));
            w.clickable(box, w.card, 10, false, click);
        }
        w.add(content, box, 2);
    }

    EditText input(String label, String value, boolean multiline) {
        var title = w.text(label, 14, w.ink, true);
        w.add(content, title, 15);
        EditText field = w.input(value, multiline);
        field.setId(View.generateViewId());
        title.setLabelFor(field.getId());
        w.add(content, field, 5);
        field.addTextChangedListener(
                new TextWatcher() {
                    public void beforeTextChanged(
                            CharSequence s, int start, int count, int after) {}

                    public void onTextChanged(CharSequence s, int start, int before, int count) {
                        dirty = true;
                    }

                    public void afterTextChanged(Editable s) {}
                });
        return field;
    }

    EditText number(String label, int value) {
        EditText e = input(label, value < 0 ? "" : Integer.toString(value), false);
        e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        return e;
    }

    Spinner choose(String label, List<String> options, String selected) {
        var title = w.text(label, 14, w.ink, true);
        w.add(content, title, 13);
        Spinner spin = new Spinner(host, Spinner.MODE_DIALOG);
        spin.setPrompt(label);
        spin.setId(View.generateViewId());
        title.setLabelFor(spin.getId());
        ArrayAdapter<String> a =
                new ArrayAdapter<>(host, android.R.layout.simple_spinner_item, options);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spin.setAdapter(a);
        spin.setSelection(Math.max(0, options.indexOf(selected)));
        spin.setMinimumHeight(w.dp(48));
        w.add(content, spin, 3);
        return spin;
    }

    CheckBox check(String label, boolean selected) {
        var c = new CheckBox(host);
        c.setText(label);
        c.setChecked(selected);
        c.setTextColor(w.ink);
        c.setTextSize(16);
        c.setMinimumHeight(w.dp(48));
        c.setOnCheckedChangeListener((v, b) -> dirty = true);
        w.add(content, c, 2);
        return c;
    }

    void confirm(String title, String message, String ok, Runnable run) {
        new AlertDialog.Builder(host)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("Cancel", null)
                .setPositiveButton(ok, (d, b) -> run.run())
                .show();
    }

    void choices(String title, List<String> values, Consumer<Integer> select) {
        new AlertDialog.Builder(host)
                .setTitle(title)
                .setItems(values.toArray(new String[0]), (d, i) -> select.accept(i))
                .setNegativeButton("Cancel", null)
                .show();
    }

    void multi(
            String title, List<String> values, Set<String> selected, Consumer<Set<String>> done) {
        var next = new LinkedHashSet<>(selected);
        boolean[] flags = new boolean[values.size()];
        for (int i = 0; i < flags.length; i++) flags[i] = next.contains(values.get(i));
        new AlertDialog.Builder(host)
                .setTitle(title)
                .setMultiChoiceItems(
                        values.toArray(new String[0]),
                        flags,
                        (dlg, i, yes) -> {
                            if (yes) next.add(values.get(i));
                            else next.remove(values.get(i));
                        })
                .setPositiveButton("Apply", (dlg, i) -> done.accept(next))
                .setNegativeButton("Cancel", null)
                .show();
    }

    void ask(String title, String label, String initial, Consumer<String> done) {
        var e = w.input(initial, false);
        e.setHint(label);
        var box = w.column();
        w.pad(box, 22, 8, 22, 0);
        box.addView(e);
        new AlertDialog.Builder(host)
                .setTitle(title)
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue", (d, b) -> done.accept(value(e)))
                .show();
    }

    public void error(String message) {
        if (host.isFinishing() || host.isDestroyed()) return;
        new AlertDialog.Builder(host)
                .setTitle("Couldn’t complete request")
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    public void notice(String text) {
        Toast.makeText(host, text, Toast.LENGTH_SHORT).show();
    }

    void get(String path, Consumer<JSONObject> done) {
        request("GET", path, null, done);
    }

    void write(String method, String path, JSONObject body, Consumer<JSONObject> done) {
        request(method, path, body, done);
    }

    void saved() {
        dirty = false;
        notice("Changes saved");
        refresh();
    }

    void clean() {
        dirty = false;
    }

    private void request(String method, String path, JSONObject body, Consumer<JSONObject> done) {
        boolean write = !method.equals("GET");
        boolean oneTimeToken = method.equals("POST") && path.equals("/personal-access-tokens");
        if (write && writing) return;
        final int current = page;
        String signature = method + " " + path + " " + body;
        String key =
                write && !oneTimeToken
                        ? pendingKeys.computeIfAbsent(signature, x -> UUID.randomUUID().toString())
                        : null;
        if (write) writing = true;
        progress.setVisibility(View.VISIBLE);
        host.request(
                method,
                path,
                body,
                key,
                new com.salesdrone.app.data.Result<>() {
                    public void success(JSONObject data) {
                        if (write) {
                            writing = false;
                            pendingKeys.remove(signature);
                        }
                        if (!host.active()) {
                            if (current == page) deferredRefresh = true;
                            return;
                        }
                        if (current != page) return;
                        progress.setVisibility(View.INVISIBLE);
                        if (write) dirty = false;
                        done.accept(data);
                        restoreScroll();
                    }

                    public void failure(com.salesdrone.app.data.ApiError e) {
                        if (write) {
                            writing = false;
                            if (e.status >= 400
                                    && e.status < 500
                                    && e.status != 408
                                    && e.status != 429) pendingKeys.remove(signature);
                        }
                        if (!host.active()) {
                            if (current == page) deferredRefresh = true;
                            return;
                        }
                        if (current != page) return;
                        progress.setVisibility(View.INVISIBLE);
                        if (e.status == 401
                                || e.status == 403
                                        && ("STALE_ACCESS".equals(e.code)
                                                || "FORBIDDEN".equals(e.code))) {
                            host.verify();
                            return;
                        }
                        error(e.getMessage());
                        if (!write) action("Retry", NativeWorkspace.this::refresh);
                    }
                });
    }

    void list(String path, String empty, Consumer<JSONObject> render) {
        listPage(path, "", empty, render);
    }

    private void listPage(String base, String cursor, String empty, Consumer<JSONObject> render) {
        get(
                cursor.isEmpty() ? base : query(base, "cursor", cursor),
                p -> {
                    List<JSONObject> rows = objs(p, "items");
                    if (rows.isEmpty() && cursor.isEmpty()) detail(empty);
                    rows.forEach(render);
                    String next = s(p, "nextCursor");
                    if (!next.isEmpty()) {
                        var more = w.button("Load more", false, () -> {});
                        more.setOnClickListener(
                                v -> {
                                    content.removeView(more);
                                    listPage(base, next, empty, render);
                                });
                        w.add(content, more, 8);
                    }
                });
    }

    void lead(JSONObject l) {
        leadRow(
                s(l, "id"), s(l, "avatarId"),
                first(l, "name", "company", "id"),
                join(s(l, "company"), s(l, "stage"), s(l, "phone")),
                () -> host.jump("lead", s(l, "id")));
    }

    static String value(EditText e) {
        return e.getText().toString().trim();
    }

    static String selected(Spinner e) {
        return e.getSelectedItem() == null ? "" : e.getSelectedItem().toString();
    }

    static String s(JSONObject o, String key) {
        return o == null || o.isNull(key) ? "" : o.optString(key);
    }

    static JSONObject obj(JSONObject o, String key) {
        JSONObject v = o == null ? null : o.optJSONObject(key);
        return v == null ? new JSONObject() : v;
    }

    static List<JSONObject> objs(JSONObject o, String key) {
        return objects(o == null ? null : o.optJSONArray(key));
    }

    static List<JSONObject> objects(JSONArray a) {
        List<JSONObject> values = new ArrayList<>();
        if (a != null)
            for (int i = 0; i < a.length(); i++) {
                JSONObject v = a.optJSONObject(i);
                if (v != null) values.add(v);
            }
        return values;
    }

    static List<String> strings(JSONObject o, String key) {
        return LeadFields.strings(o == null ? null : o.optJSONArray(key));
    }

    static List<String> keys(JSONObject o) {
        List<String> keys = new ArrayList<>();
        o.keys().forEachRemaining(keys::add);
        return keys;
    }

    static String first(JSONObject o, String... keys) {
        for (String key : keys) {
            String v = s(o, key);
            if (!v.isBlank()) return v;
        }
        return "";
    }

    static String join(String... values) {
        List<String> parts = new ArrayList<>();
        for (String v : values) if (v != null && !v.isBlank()) parts.add(v);
        return String.join(" · ", parts);
    }

    static String human(String key) {
        if (key.isEmpty()) return "";
        String v =
                key.replace('_', ' ')
                        .replaceAll("([a-z])([A-Z])", "$1 $2")
                        .toLowerCase(Locale.ROOT);
        return Character.toUpperCase(v.charAt(0)) + v.substring(1);
    }

    static JSONObject json(Object... values) {
        JSONObject o = new JSONObject();
        for (int i = 0; i < values.length; i += 2) put(o, (String) values[i], values[i + 1]);
        return o;
    }

    static JSONObject copy(JSONObject o) {
        try {
            return new JSONObject(o.toString());
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
    }

    static void put(JSONObject o, String key, Object value) {
        try {
            o.put(key, value == null ? JSONObject.NULL : value);
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
    }

    static String query(String path, String key, String value) {
        return path + (path.contains("?") ? "&" : "?") + Uri.encode(key) + "=" + Uri.encode(value);
    }

    static JSONObject version(JSONObject row) {
        return json("expectedVersion", row.optInt("version"));
    }

    static String date(JSONObject o, String key) {
        String v = s(o, key);
        if (v.isBlank()) return "";
        try {
            return java.time.Instant.parse(v)
                    .atZone(java.time.ZoneId.systemDefault())
                    .format(
                            java.time.format.DateTimeFormatter.ofLocalizedDateTime(
                                    java.time.format.FormatStyle.MEDIUM,
                                    java.time.format.FormatStyle.SHORT));
        } catch (Exception e) {
            return v;
        }
    }
}
