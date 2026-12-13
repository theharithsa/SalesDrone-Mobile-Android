package com.salesdrone.app.ui;

import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ArrayAdapter;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.Toast;

import com.salesdrone.app.BuildConfig;
import com.salesdrone.app.R;
import com.salesdrone.app.data.WorkspaceTool;
import com.salesdrone.app.telemetry.ProductAnalytics.Screen;
import com.salesdrone.app.data.ApiError;
import com.salesdrone.app.data.Result;
import com.salesdrone.app.data.WorkspaceApi.SettingsResource;

import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.TreeSet;
import java.util.function.Consumer;

/** Native workspace settings. Versioned forms edit a copy of the last server response. */
final class WorkspaceSettings {
    enum Page {
        HOME("Settings", Screen.WORKSPACE), PROFILE("Profile", Screen.SETTINGS_PROFILE),
        APPEARANCE("Appearance & time", Screen.SETTINGS_APPEARANCE), REMINDERS("Automatic reminders", Screen.SETTINGS_REMINDERS),
        EMAIL("Email preferences", Screen.SETTINGS_EMAIL), POLICY("Reports & lead access", Screen.SETTINGS_POLICY),
        FEATURES("Feature access", Screen.SETTINGS_POLICY), ABOUT("About SalesDrone", Screen.SETTINGS_ABOUT);
        final String title;
        final Screen screen;
        Page(String title, Screen screen) { this.title = title; this.screen = screen; }
    }

    private static final String[] APPEARANCE_FIELDS = {"appearance", "timezone", "displayScale", "bookMode", "accentPalette", "fontStyle"};
    private static final String[] REMINDER_FIELDS = {"automaticReminders", "reminderTime", "nextWeekRule", "moveWeekends"};
    private static final String[] EMAIL_FIELDS = {"leadUpdates", "taskUpdates", "releaseUpdates", "dailyEnabled",
            "dailyTime", "weeklyEnabled", "weeklyTime", "weeklyDay", "timezone", "digestInsights"};
    private static final String[] POLICY_FIELDS = {"exportsEnabled", "assignedOnly", "memberExportsEnabled",
            "memberIntelligenceEnabled"};
    private static final String[] DAYS = {"Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"};

    Page page = Page.HOME;
    private final Widgets w;
    private final SalesUi.Host host;
    private final Runnable redraw, signOut, diagnostics;
    private final SharedPreferences deviceAppearance;
    private JSONObject profile, current, draft;
    private LinearLayout body;
    private boolean loading, saving, stale;
    private int generation;
    private String error = "";

    WorkspaceSettings(Widgets w, SalesUi.Host host, Runnable redraw, Runnable signOut,
                      Runnable diagnostics, SharedPreferences deviceAppearance) {
        this.w = w;
        this.host = host;
        this.redraw = redraw;
        this.signOut = signOut;
        this.diagnostics = diagnostics;
        this.deviceAppearance = deviceAppearance;
    }

    void reset() {
        generation++;
        filter = "";
        page = Page.HOME;
        profile = current = draft = null;
        body = null;
        error = "";
        loading = saving = stale = false;
    }

    boolean leave(Runnable destination) {
        if (saving) {
            toast("Saving settings…");
        } else if (dirty()) {
            new AlertDialog.Builder(w.activity).setTitle("Discard unsaved settings?")
                    .setNegativeButton("Keep editing", null)
                    .setPositiveButton("Discard", (dialog, which) -> destination.run()).show();
        } else {
            destination.run();
        }
        return true;
    }

    private void open(Page next) {
        generation++;
        page = next;
        current = draft = null;
        error = "";
        loading = saving = stale = false;
        SettingsResource resource = resource();
        if (resource == null) {
            redraw.run();
            return;
        }
        loading = true;
        redraw.run();
        int request = generation;
        host.workspaceApi().readSettings(resource, new Result<JSONObject>() {
            public void success(JSONObject value) {
                if (!active(request)) return;
                loading = false;
                if (value == null) error = "These settings could not be read.";
                else {
                    current = copy(value);
                    if (resource == SettingsResource.PREFERENCES) {
                        put(profile, "preferences", value);
                        if (page == Page.APPEARANCE) put(current, "appearance", appearance(value));
                    }
                    draft = copy(current);
                }
                redraw.run();
            }
            public void failure(ApiError cause) {
                if (!active(request)) return;
                loading = false;
                error = cause.getMessage();
                redraw.run();
            }
        });
    }

    private boolean active(int request) {
        return request == generation && !w.activity.isFinishing() && !w.activity.isDestroyed();
    }

    private SettingsResource resource() {
        return switch (page) {
            case REMINDERS, APPEARANCE -> SettingsResource.PREFERENCES;
            case EMAIL -> SettingsResource.EMAIL;
            case POLICY, FEATURES -> SettingsResource.POLICY;
            default -> null;
        };
    }

    void home() { open(Page.HOME); }
    void profile() { open(Page.PROFILE); }
    private String filter = "";

    void render(LinearLayout target, JSONObject session, AccountAvatar avatar) {
        profile = session;
        body = target;
        w.add(body, w.heading(page.title), 0);
        if (loading) { hint("Loading…"); return; }
        if (!error.isEmpty()) {
            hint(error);
            if (current == null || stale) {
                button("Reload settings", () -> leave(() -> open(page)));
                return;
            }
        }
        switch (page) {
            case HOME -> {
                directory(avatar);
                diagnostics.run();
                if (host.isReview()) button("Reset review workspace", () -> new AlertDialog.Builder(w.activity)
                        .setTitle("Erase review records on this device?")
                        .setMessage("This deletes the local review records and attachments. Open the review workspace again for a fresh set.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Erase review data", (dialog, which) -> host.resetReview(signOut)).show());
                button(host.isReview() ? "Leave review workspace" : host.isDemo() ? "Leave demo" : "Sign out", signOut);
            }
            case PROFILE -> {
                JSONObject identity = profile.optJSONObject("identity"), member = profile.optJSONObject("member");
                accountRow(avatar, "Name", identity.optString("name"), null);
                row("Email", identity.optString("email"), null);
                row("Workspace role", member.optString("role"), null);
                row("Lead access", "all".equals(member.optString("scope")) ? "All permitted leads" : "Assigned leads", null);
            }
            case APPEARANCE -> {
                choice("Theme", "appearance", new String[]{"system","light","dark"},
                        new String[]{"Follow system","Light","Dark"}, "system");
                timezone("Display time zone");
                choice("Accent colour", "accentPalette", new String[]{"blue","teal","plum","clay","monochrome"},
                        new String[]{"Ocean","Forest","Plum","Terracotta","Black and white"}, "blue");
                choice("Interface font", "fontStyle", new String[]{"standard","inter","source-sans","lora","open-sans","source-serif","patrick-hand","caveat"},
                        new String[]{"Standard","Inter","Source Sans 3","Lora","Open Sans","Source Serif 4","Patrick Hand","Caveat"}, "standard");
                int[] scales = {85,90,100,110,125};
                String[] sizes = {"85%","90%","100%","110%","125%"};
                int selectedScale = draft.optInt("displayScale", 100);
                row("Display scale", selectedScale + "%", () -> picker("Display scale", sizes,
                        Arrays.asList(sizes).indexOf(selectedScale + "%"), index -> change("displayScale", scales[index])));
                toggle("Book mode", "bookMode", false);
                saveButton();
            }
            case REMINDERS -> {
                if (!intelligence()) { hint("Your administrator has turned off automatic reminders. You can still schedule tasks manually."); return; }
                hint(host.isDemo() ? "These preferences are saved on this device. The demo does not process notes."
                        : "SalesDrone sends eligible notes to Google Gemini to suggest a dated follow-up.");
                toggle("Schedule follow-ups from notes", "automaticReminders", true);
                time("Default reminder time", "reminderTime", "10:00");
                choice("Next week means", "nextWeekRule", new String[]{"seven_days","next_monday"},
                        new String[]{"Seven days after the note","Next Monday"}, "seven_days");
                toggle("Move relative weekend dates to the next working day", "moveWeekends", false);
                saveButton();
            }
            case EMAIL -> {
                toggle("Email me lead updates", "leadUpdates", true);
                toggle("Email me shared task updates", "taskUpdates", true);
                toggle("Email me release announcements", "releaseUpdates", true);
                timezone("Digest time zone");
                toggle("Daily task reminder", "dailyEnabled", true);
                if (draft.optBoolean("dailyEnabled", true)) time("Daily send time", "dailyTime", "09:00");
                toggle("Weekly task recap", "weeklyEnabled", true);
                if (draft.optBoolean("weeklyEnabled", true)) {
                    int day = draft.optInt("weeklyDay", 1);
                    row("Weekly send day", DAYS[day >= 0 && day <= 6 ? day : 1],
                            () -> picker("Weekly send day", DAYS, day, i -> change("weeklyDay", i)));
                    time("Weekly send time", "weeklyTime", "09:00");
                }
                if (intelligence()) toggle("Include AI insights in digests", "digestInsights", false);
                saveButton();
            }
            case POLICY -> {
                hint("These controls apply to the whole workspace.");
                toggle("Allow report exports", "exportsEnabled", true);
                toggle("Restrict members to assigned leads", "assignedOnly", true);
                toggle("Allow member lead exports by default", "memberExportsEnabled", true);
                saveButton();
            }
            case FEATURES -> {
                hint("Applies to members of this workspace.");
                toggle("Allow members to use AvinyaIntelligence", "memberIntelligenceEnabled", true);
                saveButton();
            }
            case ABOUT -> {
                row("SalesDrone for Android", BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")", null);
                hint("SalesDrone brings leads, conversations and follow-ups into one workspace.");
                android.widget.ImageView story = new android.widget.ImageView(w.activity);
                story.setImageResource(com.salesdrone.app.R.drawable.about_workflow);
                story.setAdjustViewBounds(true);
                story.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                w.add(body, story, 12);
                w.add(body, w.text("The story behind each row", 20, w.ink, true), 14);
                hint("A spreadsheet can hold an enquiry. SalesDrone keeps the calls, conversations and follow-ups with that record, so the next rep can see what the customer needs.");
                hint("Built for founders, independent businesses and small sales teams that start their day in a spreadsheet.");
            }
        }
    }

    private void directory(AccountAvatar avatar) {
        var search = w.search("Search settings", filter);
        w.add(body, search, 15);
        var results = w.column();
        w.add(body, results, 0);
        populate(results, avatar);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                filter = s.toString();
                populate(results, avatar);
            }
            public void afterTextChanged(Editable s) {}
        });
    }

    private void populate(LinearLayout target, AccountAvatar avatar) {
        target.removeAllViews();
        var identity = profile.optJSONObject("identity");
        String name = identity == null ? "" : identity.optString("name");
        String email = identity == null ? "" : identity.optString("email");
        String q = filter.trim().toLowerCase(Locale.ROOT);
        if (("profile account " + name + " " + email).toLowerCase(Locale.ROOT).contains(q)) {
            var line = w.row();
            w.clickable(line, w.pale, 18, false, this::profile);
            w.pad(line, 14, 14, 12, 14);
            if (avatar != null) line.addView(avatar.view(w, 44), w.dp(44), w.dp(44));
            var labels = w.column();
            w.pad(labels, 12, 0, 8, 0);
            labels.addView(w.text(name.isEmpty() ? "Profile" : name, 16, w.ink, true));
            w.add(labels, w.text(host.isDemo() ? "Demo workspace" : email, 14, w.muted, false), 4);
            line.addView(labels, w.grow());
            if (!w.narrow() && admin()) {
                var role = w.text("Admin", 12, w.muted, true);
                role.setBackground(w.surface(w.neutral, 18, false));
                w.pad(role, 10, 5, 10, 5);
                line.addView(role, Widgets.WRAP, Widgets.WRAP);
            }
            var arrow = w.icon(R.drawable.ui_arrow, w.muted);
            w.pad(arrow, 8, 0, 0, 0);
            line.addView(arrow, w.dp(25), w.dp(17));
            w.add(target, line, 16);
        }
        class Section {
            final String title;
            boolean printed;
            Section(String title) { this.title = title; }
            void entry(int icon, String label, String terms, Runnable action) {
                if (!(title+" "+label+" "+terms).toLowerCase(Locale.ROOT).contains(q)) return;
                if (!printed) {
                    var text = w.text(title.toUpperCase(Locale.getDefault()), 12, w.muted, true);
                    text.setAccessibilityHeading(true);
                    text.setLetterSpacing(.045f);
                    w.add(target, text, 23);
                    printed = true;
                }
                w.add(target, w.item(icon, label, "", action), 0);
                w.rule(target);
            }
            void tool(int icon, WorkspaceTool tool) {
                if (tool.available(profile, host.isDemo()))
                    entry(icon, tool.title, tool.slug, () -> host.openTool(tool, w.dark));
            }
        }
        var personal = new Section("Personal");
        personal.entry(R.drawable.sd_sun, Page.APPEARANCE.title, "theme dark timezone accent font display scale", () -> open(Page.APPEARANCE));
        personal.tool(R.drawable.sd_bell, WorkspaceTool.DEVICES);
        if (!host.isDemo()) personal.entry(R.drawable.sd_mail, Page.EMAIL.title, "digest weekly", () -> open(Page.EMAIL));
        personal.entry(R.drawable.sd_time, Page.REMINDERS.title, "follow-ups", () -> open(Page.REMINDERS));
        personal.tool(R.drawable.sd_archive, WorkspaceTool.ARCHIVES);
        if (admin()) {
            var workspace = new Section("Workspace");
            workspace.tool(R.drawable.ui_leads, WorkspaceTool.PEOPLE);
            workspace.entry(R.drawable.sd_file, Page.POLICY.title, "controls reports export assigned", () -> open(Page.POLICY));
            workspace.tool(R.drawable.sd_mail, WorkspaceTool.WORKSPACE_EMAIL);
            workspace.tool(R.drawable.sd_code, WorkspaceTool.DEVELOPER);
            workspace.tool(R.drawable.sd_archive, WorkspaceTool.DATA);
            var setup = new Section("Lead setup");
            setup.entry(R.drawable.sd_sliders, Page.FEATURES.title, "intelligence", () -> open(Page.FEATURES));
            setup.tool(R.drawable.sd_edit, WorkspaceTool.FIELDS);
            setup.tool(R.drawable.sd_list, WorkspaceTool.FIELD_ORDER);
            setup.tool(R.drawable.sd_grid, WorkspaceTool.HEADER);
            setup.tool(R.drawable.sd_check, WorkspaceTool.CHOICES);
            var insights = new Section("Intelligence");
            insights.tool(R.drawable.sd_chart, WorkspaceTool.INSIGHTS);
            insights.tool(R.drawable.sd_gauge, WorkspaceTool.SCORING);
            insights.tool(R.drawable.sd_search, WorkspaceTool.RESEARCH);
        }
        var about = new Section("About");
        about.entry(R.drawable.sd_grid, Page.ABOUT.title, "version", () -> open(Page.ABOUT));
        about.entry(R.drawable.sd_shield, "Privacy & data", "policy deletion diagnostics", () -> PrivacyScreen.open(w));
        if (target.getChildCount() == 0)
            w.add(target, w.text("No matching settings.", 15, w.muted, false), 18);
    }

    String appearance(JSONObject preferences) {
        String theme = preferences == null ? "system" : preferences.optString("appearance", "system");
        if ("system".equals(theme) && deviceAppearance.contains("dark"))
            return deviceAppearance.getBoolean("dark", false) ? "dark" : "light";
        return theme;
    }

    private boolean admin() {
        JSONObject member = profile.optJSONObject("member");
        return !host.isDemo() && member != null && member.optBoolean("active") && "Admin".equals(member.optString("role"));
    }

    private boolean intelligence() {
        JSONObject member = profile.optJSONObject("member");
        JSONObject access = member == null ? null : member.optJSONObject("leadFeatureAccess");
        return host.isDemo() || access == null || access.optBoolean("intelligence", true);
    }

    private void timezone(String label) {
        String selected = draft.optString("timezone", ZoneId.systemDefault().getId());
        row(label, selected, () -> {
            TreeSet<String> zones = new TreeSet<>(ZoneId.getAvailableZoneIds());
            zones.add(selected);
            LinearLayout panel = w.column();
            w.pad(panel, 20, 8, 20, 0);
            EditText query = w.input("", false);
            query.setHint("Find city or time zone");
            query.setContentDescription("Find city or time zone");
            panel.setFocusableInTouchMode(true);
            panel.addView(query);
            ArrayAdapter<String> options = new ArrayAdapter<>(w.activity, android.R.layout.simple_list_item_1, new ArrayList<>());
            ListView list = new ListView(w.activity);
            list.setAdapter(options);
            panel.addView(list, new LinearLayout.LayoutParams(Widgets.MATCH, w.dp(260)));
            Consumer<String> filter = term -> {
                String needle = term.toLowerCase(Locale.ROOT).trim().replace(' ', '_');
                options.clear();
                if (needle.isEmpty()) options.add(selected);
                for (String zone : zones) {
                    if (zone.toLowerCase(Locale.ROOT).contains(needle) && !(needle.isEmpty() && zone.equals(selected)))
                        options.add(zone);
                }
            };
            filter.accept("");
            query.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
                public void onTextChanged(CharSequence text, int start, int before, int count) { filter.accept(text.toString()); }
                public void afterTextChanged(Editable text) {}
            });
            AlertDialog dialog = new AlertDialog.Builder(w.activity).setTitle(label).setView(panel)
                    .setNegativeButton("Cancel", null).create();
            list.setOnItemClickListener((parent, view, index, id) -> {
                String chosen = options.getItem(index);
                dialog.dismiss();
                if (chosen != null) change("timezone", chosen);
            });
            dialog.show();
        });
    }

    private void picker(String label, String[] options, int checked, Consumer<Integer> choose) {
        if (saving) return;
        new AlertDialog.Builder(w.activity).setTitle(label).setSingleChoiceItems(options, checked, (dialog, which) -> {
            dialog.dismiss();
            choose.accept(which);
        }).setNegativeButton("Cancel", null).show();
    }

    private void choice(String label, String key, String[] values, String[] labels, String fallback) {
        int index = Math.max(0, Arrays.asList(values).indexOf(draft.optString(key, fallback)));
        row(label, labels[index], () -> picker(label, labels, index, i -> change(key, values[i])));
    }

    private void time(String label, String key, String fallback) {
        LocalTime parsed;
        try { parsed = LocalTime.parse(draft.optString(key, fallback)); }
        catch (java.time.DateTimeException e) { parsed = LocalTime.parse(fallback); }
        LocalTime value = parsed;
        row(label, value.toString(), () -> {
            if (saving) return;
            new TimePickerDialog(w.activity, (picker, hour, minute) -> change(key,
                    String.format(Locale.ROOT, "%02d:%02d", hour, minute)), value.getHour(), value.getMinute(),
                    android.text.format.DateFormat.is24HourFormat(w.activity)).show();
        });
    }

    private void toggle(String label, String key, boolean fallback) {
        Switch control = new Switch(w.activity);
        control.setText(label);
        control.setTextColor(w.ink);
        control.setMinHeight(w.dp(52));
        control.setChecked(draft.optBoolean(key, fallback));
        control.setEnabled(!saving);
        control.setOnCheckedChangeListener((v, on) -> change(key, on));
        w.add(body, control, 2);
    }

    private void change(String key, Object value) {
        if (saving) return;
        put(draft, key, value);
        error = "";
        redraw.run();
    }

    private void saveButton() {
        android.widget.Button button = w.button(saving ? "Saving…" : "Save changes", true, this::save);
        button.setEnabled(!saving && dirty());
        button.setAlpha(button.isEnabled() ? 1f : .6f);
        w.add(body, button, 12);
    }

    private boolean dirty() { return current != null && draft != null && !current.toString().equals(draft.toString()); }

    private void save() {
        if (!dirty() || saving || stale) return;
        SettingsResource resource = resource();
        if ((resource == SettingsResource.POLICY && !admin()) || (resource == SettingsResource.EMAIL && host.isDemo())) return;
        JSONObject payload = new JSONObject();
        if (resource == SettingsResource.PREFERENCES) {
            // A partial PATCH preserves changes from other clients to unrelated account preferences.
            for (String key : page == Page.APPEARANCE ? APPEARANCE_FIELDS : REMINDER_FIELDS) {
                if (draft.has(key) && !java.util.Objects.equals(current.opt(key), draft.opt(key)))
                    put(payload, key, draft.opt(key));
            }
        } else {
            put(payload, "expectedVersion", current.optInt("version"));
            for (String key : resource == SettingsResource.POLICY ? POLICY_FIELDS : EMAIL_FIELDS)
                if (draft.has(key)) put(payload, key, draft.opt(key));
        }
        saving = true;
        error = "";
        redraw.run();
        int request = generation;
        host.workspaceApi().updateSettings(resource, payload, new Result<JSONObject>() {
            public void success(JSONObject response) {
                if (!active(request)) return;
                saving = false;
                current = response;
                draft = copy(response);
                if (resource == SettingsResource.PREFERENCES) {
                    put(profile, "preferences", response);
                    if (payload.has("appearance")) deviceAppearance.edit().remove("dark").apply();
                    if (page == Page.APPEARANCE) {
                        current = copy(response);
                        put(current, "appearance", appearance(response));
                        draft = copy(current);
                    }
                }
                if (resource == SettingsResource.POLICY) put(profile, "workspaceSettings", response);
                toast("Settings saved");
                redraw.run();
            }
            public void failure(ApiError cause) {
                if (!active(request)) return;
                saving = false;
                stale = cause.status == 409;
                error = cause.getMessage();
                redraw.run();
            }
        });
    }

    private static JSONObject copy(JSONObject value) {
        try { return new JSONObject(value.toString()); }
        catch (JSONException e) { throw new IllegalStateException(e); }
    }
    private static void put(JSONObject target, String key, Object value) {
        try { target.put(key, value); }
        catch (JSONException e) { throw new IllegalArgumentException(e); }
    }
    private void accountRow(AccountAvatar avatar, String title, String value, Runnable action) {
        LinearLayout line = w.row();
        w.pad(line, 4, 12, 4, 12);
        int size = action == null ? 72 : 48;
        line.addView(avatar.view(w, size), w.dp(size), w.dp(size));
        LinearLayout labels = w.column();
        w.pad(labels, 14, 0, 0, 0);
        labels.addView(w.text(title, 16, w.ink, true));
        labels.addView(w.text(value, 15, w.muted, false));
        line.addView(labels, w.grow());
        if (action != null) w.clickable(line, w.paper, 10, false, action);
        w.add(body, line, 6);
    }
    private void row(String title, String value, Runnable action) {
        LinearLayout box = w.item(0, title, value, action);
        box.setEnabled(!saving);
        w.rule(body);
        w.add(body, box, 2);
    }
    private void hint(String value) { w.add(body, w.text(value, 15, w.muted, false), 10); }
    private void button(String label, Runnable action) { w.add(body, w.button(label, false, action), 8); }
    private void toast(String text) { Toast.makeText(w.activity, text, Toast.LENGTH_SHORT).show(); }
}
