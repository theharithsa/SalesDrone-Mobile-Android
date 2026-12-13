package com.salesdrone.app.ui;

import static com.salesdrone.app.ui.NativeWorkspace.*;

import android.app.AlertDialog;
import android.widget.*;

import org.json.*;

import java.util.*;
import java.util.function.Consumer;

final class WorkspaceAdmin {
    private final NativeWorkspace screen;

    WorkspaceAdmin(NativeWorkspace screen) {
        this.screen = screen;
    }

    void open() {
        screen.show(screen.host.tool.title);
        switch (screen.host.tool) {
            case FIELDS, FIELD_ORDER, HEADER, CHOICES ->
                    screen.get("/field-options", v -> new FieldConfiguration(screen, v).open());
            case INSIGHTS -> insights();
            case SCORING -> screen.get("/scoring-settings", this::scoring);
            case RESEARCH -> research();
            case PEOPLE -> people();
            case ARCHIVES -> archives();
            case DEVICES -> devices();
            case DEVELOPER -> tokens();
            case DATA -> reset();
            case WORKSPACE_EMAIL -> email();
            default -> throw new IllegalStateException("Unknown workspace settings");
        }
    }

    private void patch(String path, JSONObject body) {
        screen.write("PATCH", path, body, v -> screen.saved());
    }

    private void insights() {
        screen.get(
                "/ai-settings",
                r -> {
                    var mode =
                            screen.choose(
                                    "When to generate insights",
                                    List.of("Manual", "Automatic"),
                                    "automatic".equals(s(r, "insightMode"))
                                            ? "Automatic"
                                            : "Manual");
                    var instructions =
                            screen.input("Briefing instructions", s(r, "instructions"), true);
                    screen.action(
                            "Use default instructions",
                            () -> {
                                instructions.setText("");
                                instructions.setHint(s(r, "defaultInstructions"));
                            });
                    screen.detail(s(r, "defaultInstructions"));
                    screen.primary(
                            "Save preferences",
                            () ->
                                    patch(
                                            "/ai-settings",
                                            json(
                                                    "expectedVersion",
                                                    r.optInt("version"),
                                                    "instructions",
                                                    value(instructions),
                                                    "insightMode",
                                                    mode.getSelectedItemPosition() == 0
                                                            ? "manual"
                                                            : "automatic")));
                });
    }

    private void scoring(JSONObject r) {
        screen.show("Lead scoring");
        var on = screen.check("Enable lead scoring", r.optBoolean("enabled"));
        var factors = objs(r, "factors");
        for (String group : List.of("fit", "intent", "risk")) {
            screen.section(human(group));
            for (var f : factors)
                if (group.equals(s(f, "group")))
                    screen.row(
                            s(f, "label"),
                            join(
                                    s(f, "weight") + " points",
                                    f.optBoolean("enabled") ? "Enabled" : "Disabled"),
                            () -> {
                                put(r, "enabled", on.isChecked());
                                screen.push(() -> factor(r, f, false));
                            });
            screen.action(
                    "Add " + group + " factor",
                    () -> {
                        put(r, "enabled", on.isChecked());
                        screen.push(
                                () ->
                                        factor(
                                                r,
                                                json(
                                                        "id",
                                                        "factor_"
                                                                + UUID.randomUUID()
                                                                        .toString()
                                                                        .substring(0, 8),
                                                        "group",
                                                        group,
                                                        "weight",
                                                        10,
                                                        "enabled",
                                                        true),
                                                true));
                    });
        }
        screen.primary(
                "Save scoring settings",
                () ->
                        patch(
                                "/scoring-settings",
                                json(
                                        "expectedVersion",
                                        r.optInt("version"),
                                        "enabled",
                                        on.isChecked(),
                                        "factors",
                                        r.optJSONArray("factors"))));
    }

    private void factor(JSONObject r, JSONObject f, boolean add) {
        screen.show(add ? "New scoring factor" : s(f, "label"));
        var name = screen.input("Factor name", s(f, "label"), false);
        var weight = screen.number("Weight", f.optInt("weight"));
        var evidence = screen.input("Evidence condition", s(f, "description"), true);
        var enabled = screen.check("Enabled", f.optBoolean("enabled"));
        Runnable save =
                () -> {
                    try {
                        JSONObject next =
                                json(
                                        "id",
                                        s(f, "id"),
                                        "group",
                                        s(f, "group"),
                                        "label",
                                        value(name),
                                        "weight",
                                        Integer.parseInt(value(weight)),
                                        "description",
                                        value(evidence),
                                        "enabled",
                                        enabled.isChecked());
                        var items = new JSONArray();
                        for (var item : objs(r, "factors"))
                            items.put(s(item, "id").equals(s(f, "id")) ? next : item);
                        if (add) items.put(next);
                        screen.write(
                                "PATCH",
                                "/scoring-settings",
                                json(
                                        "expectedVersion",
                                        r.optInt("version"),
                                        "enabled",
                                        r.optBoolean("enabled"),
                                        "factors",
                                        items),
                                v -> {
                                    screen.notice("Factor saved");
                                    screen.open();
                                });
                    } catch (NumberFormatException e) {
                        weight.setError("Enter a whole number");
                    }
                };
        screen.primary("Save factor", save);
        if (!add)
            screen.action(
                    "Remove factor",
                    () ->
                            screen.confirm(
                                    "Remove this factor?",
                                    s(f, "label"),
                                    "Remove",
                                    () -> {
                                        var kept = new JSONArray();
                                        for (var item : objs(r, "factors"))
                                            if (!s(item, "id").equals(s(f, "id"))) kept.put(item);
                                        screen.write(
                                                "PATCH",
                                                "/scoring-settings",
                                                json(
                                                        "expectedVersion",
                                                        r.optInt("version"),
                                                        "enabled",
                                                        r.optBoolean("enabled"),
                                                        "factors",
                                                        kept),
                                                v -> screen.open());
                                    }));
    }

    private void research() {
        screen.get(
                "/lead-research-settings",
                r -> {
                    var selects = new LinkedHashMap<String, Map<String, CheckBox>>();
                    for (String key :
                            List.of("convertedStages", "failedStages", "archiveReviewStages")) {
                        screen.section(human(key));
                        var boxes = new LinkedHashMap<String, CheckBox>();
                        for (String stage : strings(obj(screen.host.fields, "values"), "stage"))
                            boxes.put(stage, screen.check(stage, strings(r, key).contains(stage)));
                        selects.put(key, boxes);
                    }
                    var days =
                            screen.number(
                                    "Days of inactivity",
                                    r.isNull("inactivityDays") ? -1 : r.optInt("inactivityDays"));
                    var timezone = screen.input("Workspace time zone", s(r, "timezone"), false);
                    var index =
                            screen.check(
                                    "Index lead evidence for the assistant",
                                    r.optBoolean("indexingEnabled"));
                    screen.primary(
                            "Save research settings",
                            () -> {
                                var body = version(r);
                                for (var entry : selects.entrySet())
                                    put(body, entry.getKey(), checked(entry.getValue()));
                                try {
                                    put(
                                            body,
                                            "inactivityDays",
                                            value(days).isEmpty()
                                                    ? null
                                                    : Integer.parseInt(value(days)));
                                } catch (NumberFormatException e) {
                                    days.setError("Enter a whole number");
                                    return;
                                }
                                put(body, "timezone", value(timezone));
                                put(body, "indexingEnabled", index.isChecked());
                                patch("/lead-research-settings", body);
                            });
                    screen.section("Evidence index");
                    screen.get(
                            "/lead-assistant/index",
                            v -> {
                                screen.row(
                                        first(v, "status", "note"),
                                        join(
                                                s(v, "scanned") + " scanned",
                                                s(v, "pending") + " pending",
                                                s(v, "failed") + " failed"),
                                        null);
                                screen.detail(s(v, "note"));
                                if (v.optBoolean("canManage") && v.optBoolean("enabled"))
                                    screen.action(
                                            "Update evidence index",
                                            () ->
                                                    screen.write(
                                                            "POST",
                                                            "/lead-assistant/index",
                                                            json(),
                                                            x -> screen.refresh()));
                            });
                });
    }

    static JSONArray checked(Map<String, CheckBox> map) {
        var result = new JSONArray();
        map.forEach(
                (k, b) -> {
                    if (b.isChecked()) result.put(k);
                });
        return result;
    }

    private void archives() {
        screen.list(
                "/archived-leads?limit=25",
                "No archived leads.",
                l -> {
                    screen.leadRow(
                            s(l, "id"), s(l, "avatarId"),
                            first(l, "name", "company"),
                            join(
                                    s(l, "company"),
                                    s(l, "phone"),
                                    s(l, "email"),
                                    date(l, "archivedAt")),
                            () -> screen.host.jump("lead", s(l, "id")));
                    if (screen.host.has("leads:edit"))
                        screen.action(
                                "Restore " + s(l, "name"),
                                () ->
                                        screen.confirm(
                                                "Restore lead?",
                                                s(l, "name") + " will return to active leads.",
                                                "Restore",
                                                () ->
                                                        screen.write(
                                                                "POST",
                                                                "/leads/" + s(l, "id") + "/restore",
                                                                version(l),
                                                                v -> screen.saved())));
                });
    }

    private void devices() {
        screen.primary(
                "Enable reminders on this device", () -> screen.host.device(null, screen::refresh));
        screen.section("Registered devices");
        screen.list(
                "/devices?limit=25",
                "No registered devices.",
                d -> {
                    screen.row(
                            first(d, "label", "platform"),
                            join(
                                    d.optBoolean("enabled") ? "Enabled" : "Disabled",
                                    date(d, "lastSeenAt")),
                            () ->
                                    screen.push(
                                            () -> {
                                                screen.show(first(d, "label", "platform"));
                                                if (d.optBoolean("enabled"))
                                                    screen.action(
                                                            "Send test reminder",
                                                            () ->
                                                                    screen.write(
                                                                            "POST",
                                                                            "/devices/"
                                                                                    + s(d, "id")
                                                                                    + "/test",
                                                                            json(),
                                                                            v ->
                                                                                    screen.notice(
                                                                                            "Test reminder"
                                                                                                + " queued")));
                                                screen.action(
                                                        "Revoke device",
                                                        () ->
                                                                screen.confirm(
                                                                        "Revoke reminders?",
                                                                        s(d, "label"),
                                                                        "Revoke",
                                                                        () ->
                                                                                screen.host.device(
                                                                                        s(d, "id"),
                                                                                        screen
                                                                                                ::pop)));
                                            }));
                });
    }

    private void tokens() {
        screen.action("API reference", () -> screen.push(new ApiReference(screen)::open));
        screen.get(
                "/personal-access-tokens",
                r -> {
                    screen.primary("Create access token", () -> screen.push(() -> tokenForm(r)));
                    screen.section("Access tokens");
                    tokenPage(r);
                });
    }

    private void tokenPage(JSONObject p) {
        if (objs(p, "items").isEmpty()) screen.detail("No access tokens.");
        for (var t : objs(p, "items"))
            screen.row(
                    s(t, "name"),
                    join(first(t, "status", "prefix"), date(t, "expiresAt")),
                    () ->
                            screen.push(
                                    () -> {
                                        screen.show(s(t, "name"));
                                        screen.detail("Expires " + date(t, "expiresAt"));
                                        screen.detail(String.join("\n", strings(t, "scopes")));
                                        if (t.isNull("revokedAt"))
                                            screen.action(
                                                    "Revoke access token",
                                                    () ->
                                                            screen.confirm(
                                                                    "Revoke this token?",
                                                                    s(t, "name")
                                                                            + " will lose access.",
                                                                    "Revoke",
                                                                    () ->
                                                                            screen.write(
                                                                                    "DELETE",
                                                                                    "/personal-access-tokens/"
                                                                                            + s(
                                                                                                    t,
                                                                                                    "id"),
                                                                                    json(),
                                                                                    v ->
                                                                                            screen
                                                                                                    .open())));
                                    }));
        if (!s(p, "nextCursor").isEmpty())
            screen.action(
                    "More tokens",
                    () ->
                            screen.push(
                                    () -> {
                                        screen.show("Access tokens");
                                        screen.get(
                                                query(
                                                        "/personal-access-tokens",
                                                        "cursor",
                                                        s(p, "nextCursor")),
                                                this::tokenPage);
                                    }));
    }

    private void tokenForm(JSONObject r) {
        screen.show("New access token");
        var name = screen.input("Token name", "", false);
        var expiry = screen.choose("Expires in days", List.of("7", "30", "90"), "30");
        var scopes = new LinkedHashMap<String, CheckBox>();
        screen.section("Permissions");
        for (var sc : objs(r, "availableScopes"))
            scopes.put(
                    s(sc, "id"),
                    screen.check(s(sc, "description"), s(sc, "id").equals("leads:read")));
        screen.primary(
                "Create token",
                () ->
                        screen.write(
                                "POST",
                                "/personal-access-tokens",
                                json(
                                        "name",
                                        value(name),
                                        "scopes",
                                        checked(scopes),
                                        "expiresInDays",
                                        Integer.parseInt(selected(expiry))),
                                v -> {
                                    screen.open();
                                    var secret =
                                            screen.w.text(s(v, "token"), 16, screen.w.ink, false);
                                    secret.setTag("data-dtrum-mask");
                                    secret.setTextIsSelectable(true);
                                    screen.w.pad(secret, 20, 12, 20, 12);
                                    secret.setImportantForAutofill(
                                            android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
                                    var dialog =
                                            new AlertDialog.Builder(screen.host)
                                                    .setTitle("Save your token now")
                                                    .setMessage(screen.host.isReview()
                                                            ? "This token belongs to the review workspace on this device."
                                                            : null)
                                                    .setView(secret)
                                                    .setPositiveButton("Done", null)
                                                    .create();
                                    dialog.getWindow()
                                            .addFlags(
                                                    android.view.WindowManager.LayoutParams
                                                            .FLAG_SECURE);
                                    dialog.setOnDismissListener(d -> secret.setText(""));
                                    dialog.show();
                                }));
    }

    private void people() {
        screen.primary("Invite member", () -> screen.push(() -> grant(null)));
        screen.section("Workspace members");
        screen.list(
                "/members?limit=100",
                "No members.",
                m -> {
                    boolean editable = !"Admin".equals(s(m, "role"));
                    screen.row(
                            first(m, "name", "email"),
                            join(
                                    s(m, "email"),
                                    s(m, "role"),
                                    m.optBoolean("active") ? "Active" : "Inactive"),
                            editable ? () -> screen.push(() -> grant(m)) : null);
                });
        screen.section("Invitations");
        screen.list(
                "/invitations?limit=100",
                "No invitations.",
                i ->
                        screen.row(
                                s(i, "email"),
                                join(s(i, "role"), s(i, "status")),
                                () ->
                                        screen.push(
                                                () -> {
                                                    screen.show(s(i, "email"));
                                                    screen.detail(
                                                            join(s(i, "role"), s(i, "status")));
                                                    if ("Pending".equalsIgnoreCase(s(i, "status"))
                                                            || s(i, "status").isEmpty()) {
                                                        screen.action(
                                                                "Resend invitation",
                                                                () ->
                                                                        screen.write(
                                                                                "POST",
                                                                                "/email/invitations/"
                                                                                        + s(i, "id")
                                                                                        + "/resend",
                                                                                version(i),
                                                                                v ->
                                                                                        screen
                                                                                                .notice(
                                                                                                        "Invitation"
                                                                                                            + " queued")));
                                                        screen.action(
                                                                "Revoke invitation",
                                                                () ->
                                                                        screen.confirm(
                                                                                "Revoke"
                                                                                    + " invitation?",
                                                                                s(i, "email"),
                                                                                "Revoke",
                                                                                () ->
                                                                                        screen
                                                                                                .write(
                                                                                                        "DELETE",
                                                                                                        "/invitations/"
                                                                                                                + s(
                                                                                                                        i,
                                                                                                                        "id"),
                                                                                                        null,
                                                                                                        v ->
                                                                                                                screen
                                                                                                                        .pop())));
                                                    }
                                                })));
    }

    private void grant(JSONObject old) {
        boolean newMember = old == null;
        JSONObject m = newMember ? json() : old;
        screen.show(newMember ? "Invite member" : first(m, "name", "email"));
        var email = newMember ? screen.input("Email address", "", false) : null;
        var role = screen.choose("Role", List.of("Viewer", "SDR"), s(m, "role"));
        var scope =
                screen.choose(
                        "Lead visibility",
                        List.of("Assigned leads", "All leads"),
                        s(m, "scope").equals("all") ? "All leads" : "Assigned leads");
        var active = newMember ? null : screen.check("Member is active", m.optBoolean("active"));
        var exports =
                newMember
                        ? null
                        : screen.choose(
                                "Export access",
                                List.of("inherit", "allow", "deny"),
                                s(m, "leadExportAccess"));
        var caps = new LinkedHashMap<String, CheckBox>();
        var list = strings(m, "capabilities");
        screen.section("Permissions");
        var custom = screen.check("Customize role permissions", !newMember);
        for (String c :
                List.of(
                        "leads:read",
                        "leads:create",
                        "leads:edit",
                        "activities:write",
                        "tasks:write",
                        "imports:read",
                        "imports:write",
                        "imports:share",
                        "hygiene:read",
                        "hygiene:run",
                        "hygiene:ai",
                        "assistant:query"))
            caps.put(
                    c,
                    screen.check(
                            human(c.replace(':', ' ')),
                            list.contains(c) || c.equals("leads:read")));
        screen.primary(
                newMember ? "Send invitation" : "Save access",
                () -> {
                    var body =
                            json(
                                    "role",
                                    selected(role),
                                    "scope",
                                    scope.getSelectedItemPosition() == 0 ? "assigned" : "all");
                    if (custom.isChecked()) put(body, "capabilities", checked(caps));
                    if (newMember) put(body, "email", value(email));
                    else {
                        put(body, "active", active.isChecked());
                        put(body, "expectedVersion", m.optInt("version"));
                        put(body, "leadExportAccess", selected(exports));
                    }
                    screen.write(
                            newMember ? "POST" : "PATCH",
                            newMember ? "/invitations" : "/members/" + first(m, "uid", "id"),
                            body,
                            v -> {
                                screen.notice(newMember ? "Invitation created" : "Access updated");
                                screen.pop();
                            });
                });
    }

    private void reset() {
        screen.get(
                "/lead-data-reset",
                r -> {
                    JSONObject job = obj(r, "job");
                    if (job.length() > 0) {
                        screen.row(
                                first(job, "status", "phase"),
                                join(
                                        s(job, "deletedRecords") + " records removed",
                                        s(job, "deletedFiles") + " files removed"),
                                null);
                        screen.detail(s(job, "lastError"));
                        if ("Blocked".equals(s(job, "status")))
                            screen.action(
                                    "Resume deletion",
                                    () ->
                                            screen.confirm(
                                                    "Resume this deletion?",
                                                    "The existing deletion job will continue.",
                                                    "Resume",
                                                    () ->
                                                            screen.write(
                                                                    "POST",
                                                                    "/lead-data-reset/"
                                                                            + s(job, "id")
                                                                            + "/resume",
                                                                    version(job),
                                                                    v -> screen.refresh())));
                    }
                    screen.action("Refresh status", screen::refresh);
                    if (!r.optBoolean("active"))
                        screen.action(
                                "Preview data deletion",
                                () ->
                                        screen.write(
                                                "POST",
                                                "/lead-data-reset/preview",
                                                json(),
                                                p ->
                                                        screen.push(
                                                                () -> {
                                                                    var counts = obj(p, "counts");
                                                                    screen.show(
                                                                            "Review data deletion");
                                                                    screen.detail(
                                                                            s(counts, "leads")
                                                                                    + " leads,"
                                                                                    + " including "
                                                                                    + s(
                                                                                            counts,
                                                                                            "archived")
                                                                                    + " archived."
                                                                                    + " Leads added"
                                                                                    + " before"
                                                                                    + " confirmation"
                                                                                    + " are included.");
                                                                    screen.detail(
                                                                            "This permanently"
                                                                                + " removes lead"
                                                                                + " records, files,"
                                                                                + " comments, and"
                                                                                + " related"
                                                                                + " tasks.");
                                                                    var ack =
                                                                            screen.check(
                                                                                    "I understand"
                                                                                        + " that"
                                                                                        + " this"
                                                                                        + " deletion"
                                                                                        + " is permanent",
                                                                                    false);
                                                                    var text =
                                                                            screen.input(
                                                                                    "Type DELETE"
                                                                                        + " ALL LEADS",
                                                                                    "",
                                                                                    false);
                                                                    screen.primary(
                                                                            "Delete all leads",
                                                                            () -> {
                                                                                if (!ack.isChecked()
                                                                                        || !value(
                                                                                                        text)
                                                                                                .equals(
                                                                                                        "DELETE"
                                                                                                            + " ALL LEADS")) {
                                                                                    screen.error(
                                                                                            "Acknowledge"
                                                                                                + " the deletion"
                                                                                                + " and enter"
                                                                                                + " the complete"
                                                                                                + " confirmation.");
                                                                                    return;
                                                                                }
                                                                                screen.write(
                                                                                        "POST",
                                                                                        "/lead-data-reset",
                                                                                        json(
                                                                                                "previewId",
                                                                                                s(
                                                                                                        p,
                                                                                                        "previewId"),
                                                                                                "confirmation",
                                                                                                value(
                                                                                                        text)),
                                                                                        v ->
                                                                                                screen
                                                                                                        .open());
                                                                            });
                                                                })));
                });
    }

    private void members(String path, List<JSONObject> rows, Consumer<List<JSONObject>> done) {
        screen.get(
                path,
                v -> {
                    rows.addAll(objs(v, "items"));
                    String next = s(v, "nextCursor");
                    if (next.isEmpty()) done.accept(rows);
                    else members(query("/members?limit=100", "cursor", next), rows, done);
                });
    }

    private void email() {
        screen.row(
                "Workspace delivery",
                "Delivery rules and recipients",
                () -> screen.push(this::delivery));
        screen.row("Email beta", "Member access to conversations", () -> screen.push(this::beta));
        screen.row(
                "Templates and tests",
                "Preview messages and request a test delivery",
                () -> screen.push(this::templates));
        screen.row(
                "Delivery history",
                "See recent attempts and outcomes",
                () ->
                        screen.push(
                                () -> {
                                    screen.show("Delivery history");
                                    screen.list(
                                            "/email/deliveries?limit=12",
                                            "No email deliveries.",
                                            d ->
                                                    screen.row(
                                                            human(s(d, "event")),
                                                            join(
                                                                    s(d, "state"),
                                                                    date(d, "createdAt"),
                                                                    s(d, "reason")),
                                                            null));
                                }));
    }

    private void delivery() {
        screen.show("Workspace delivery");
        screen.get(
                "/email/settings",
                r ->
                        members(
                                "/members?limit=100",
                                new ArrayList<>(),
                                members -> {
                                    var enabled =
                                            screen.check(
                                                    "Enable workspace email",
                                                    r.optBoolean("enabled"));
                                    var releases =
                                            screen.check(
                                                    "Send release announcements",
                                                    r.optBoolean("releaseAnnouncementsEnabled"));
                                    var box = new LinkedHashMap<String, CheckBox>();
                                    var events = obj(r, "events");
                                    for (String k : keys(events))
                                        box.put(k, screen.check(human(k), events.optBoolean(k)));
                                    var ids = new ArrayList<>(List.of(""));
                                    var names = new ArrayList<>(List.of("No additional recipient"));
                                    for (var m : members)
                                        if (m.optBoolean("active")
                                                && (!obj(screen.host.profile, "workspaceSettings")
                                                                .optBoolean("assignedOnly", true)
                                                        || "Admin".equals(s(m, "role")))) {
                                            ids.add(first(m, "uid", "id"));
                                            names.add(first(m, "name", "email"));
                                        }
                                    var to =
                                            screen.choose(
                                                    "Outcome recipient",
                                                    names,
                                                    names.get(
                                                            Math.max(
                                                                    0,
                                                                    ids.indexOf(
                                                                            s(
                                                                                    r,
                                                                                    "outcomeRecipientUid")))));
                                    screen.primary(
                                            "Save delivery settings",
                                            () -> {
                                                var e = json();
                                                box.forEach((k, b) -> put(e, k, b.isChecked()));
                                                patch(
                                                        "/email/settings",
                                                        json(
                                                                "expectedVersion",
                                                                r.optInt("version"),
                                                                "enabled",
                                                                enabled.isChecked(),
                                                                "releaseAnnouncementsEnabled",
                                                                releases.isChecked(),
                                                                "events",
                                                                e,
                                                                "outcomeRecipientUid",
                                                                to.getSelectedItemPosition() == 0
                                                                        ? null
                                                                        : ids.get(
                                                                                to
                                                                                        .getSelectedItemPosition())));
                                            });
                                }));
    }

    private void beta() {
        screen.show("Email beta access");
        screen.get(
                "/email/beta/settings",
                r ->
                        members(
                                "/members?limit=100",
                                new ArrayList<>(),
                                rows -> {
                                    var on =
                                            screen.check(
                                                    "Enable email beta", r.optBoolean("enabled"));
                                    var boxes = new LinkedHashMap<String, CheckBox>();
                                    var ids = strings(r, "memberIds");
                                    for (var m : rows) {
                                        String id = first(m, "uid", "id");
                                        boxes.put(
                                                id,
                                                screen.check(
                                                        first(m, "name", "email"),
                                                        ids.contains(id)));
                                    }
                                    screen.primary(
                                            "Save beta access",
                                            () ->
                                                    patch(
                                                            "/email/beta/settings",
                                                            json(
                                                                    "expectedVersion",
                                                                    r.optInt("version"),
                                                                    "enabled",
                                                                    on.isChecked(),
                                                                    "memberIds",
                                                                    checked(boxes))));
                                }));
    }

    private void templates() {
        screen.show("Email templates");
        screen.get(
                "/email/settings",
                r -> {
                    var ids = keys(obj(r, "events"));
                    ids.add("release");
                    ids.add("test");
                    var select =
                            screen.choose(
                                    "Template",
                                    ids.stream()
                                            .map(NativeWorkspace::human)
                                            .collect(java.util.stream.Collectors.toList()),
                                    "Delivery check");
                    screen.action(
                            "Preview template",
                            () ->
                                    screen.write(
                                            "POST",
                                            "/email/preview",
                                            json(
                                                    "template",
                                                    ids.get(select.getSelectedItemPosition())),
                                            p -> {
                                                screen.push(
                                                        () -> {
                                                            screen.show(s(p, "subject"));
                                                            screen.detail(s(p, "text"));
                                                        });
                                            }));
                    if (r.optBoolean("deliveryReady")) {
                        var scenario =
                                screen.choose(
                                        "Test outcome", List.of("Delivery", "Bounce"), "Delivery");
                        screen.action(
                                "Send test email",
                                () ->
                                        screen.confirm(
                                                "Send a test email?",
                                                "A test of the selected template will be sent to"
                                                    + " your account.",
                                                "Send test",
                                                () ->
                                                        screen.write(
                                                                "POST",
                                                                "/email/test",
                                                                json(
                                                                        "template",
                                                                        ids.get(
                                                                                select
                                                                                        .getSelectedItemPosition()),
                                                                        "scenario",
                                                                        scenario
                                                                                                .getSelectedItemPosition()
                                                                                        == 0
                                                                                ? "delivery"
                                                                                : "bounce"),
                                                                v ->
                                                                        screen.notice(
                                                                                "Test email"
                                                                                    + " queued"))));
                    }
                });
    }
}
