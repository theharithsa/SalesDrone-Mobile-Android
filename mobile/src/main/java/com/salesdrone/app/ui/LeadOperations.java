package com.salesdrone.app.ui;

import static com.salesdrone.app.ui.NativeWorkspace.*;

import android.app.*;
import android.widget.*;

import com.salesdrone.app.WorkspaceToolActivity.Document;

import org.json.*;

import java.time.*;
import java.util.*;
import java.util.function.Consumer;

final class LeadOperations {
    private final NativeWorkspace screen;
    private final Map<String, Document> localFiles = new LinkedHashMap<>();
    private final Map<String, Document> pending = new HashMap<>();

    LeadOperations(NativeWorkspace screen) {
        this.screen = screen;
    }

    private String path() {
        return "/leads/" + screen.host.leadId;
    }

    void open() {
        String section = screen.host.section;
        String title =
                switch (section) {
                    case "files" -> "Lead files";
                    case "score" -> "Lead score";
                    case "manage" -> "Manage lead";
                    case "tasks" -> "Reminder assignments";
                    default -> "Timeline";
                };
        screen.show(title);
        screen.get(
                path(),
                l -> {
                    screen.detail(first(l, "name", "company"));
                    switch (section) {
                        case "files" -> files();
                        case "score" -> score();
                        case "tasks" -> tasks();
                        case "timeline" -> timeline();
                        default -> manage(l);
                    }
                });
    }

    private void score() {
        if (!screen.host.feature("intelligence")) {
            screen.detail("Scoring is disabled for this workspace.");
            return;
        }
        screen.get(
                path() + "/score",
                r -> {
                    screen.row(
                            r.isNull("score") ? "Awaiting score" : s(r, "score") + " / 100",
                            join(s(r, "band"), s(r, "status")),
                            null);
                    for (String k : List.of("fit", "intent", "penalty"))
                        if (!r.isNull(k)) screen.metric(human(k), r.optInt(k), 100, null);
                    screen.detail(date(r, "scoredAt"));
                    for (var f : objs(r, "factors")) {
                        StringBuilder text = new StringBuilder(human(s(f, "state")));
                        for (var e : objs(f, "evidence")) text.append("\n").append(s(e, "quote"));
                        screen.row(s(f, "label"), text.toString(), null);
                    }
                    if (!screen.host.demo)
                        screen.action(
                                "Refresh score",
                                () ->
                                        screen.write(
                                                "POST",
                                                path() + "/score/refresh",
                                                json(),
                                                v -> screen.refresh()));
                });
    }

    private void manage(JSONObject lead) {
        if (screen.host.demo) {
            screen.detail("Sign in to manage assignments, outreach preferences, and archives.");
            return;
        }
        if (screen.host.has("assignments:write"))
            screen.action(
                    "Change lead owner",
                    () ->
                            assignee(
                                    true,
                                    id ->
                                            screen.write(
                                                    "PATCH",
                                                    path() + "/assignment",
                                                    json(
                                                            "assignedToUid",
                                                            id,
                                                            "expectedVersion",
                                                            lead.optInt("version")),
                                                    v -> screen.saved())));
        if (!screen.host.has("leads:edit")) return;
        boolean blocked = lead.optBoolean("doNotContact");
        screen.section("Outreach");
        screen.detail(
                blocked
                        ? join("Do not contact", s(lead, "suppressionReason"))
                        : "Outreach allowed");
        if (blocked)
            screen.action(
                    "Allow outreach",
                    () ->
                            screen.confirm(
                                    "Allow outreach?",
                                    "This lead will be eligible for follow-ups.",
                                    "Allow",
                                    () -> suppression(lead, false, "")));
        else
            screen.action(
                    "Mark do not contact",
                    () ->
                            screen.ask(
                                    "Do not contact",
                                    "Reason",
                                    "",
                                    text -> {
                                        if (text.isBlank())
                                            screen.error("Enter an outreach suppression reason.");
                                        else suppression(lead, true, text);
                                    }));
        screen.section("Archive");
        screen.action(
                "Archive lead",
                () ->
                        screen.confirm(
                                "Archive this lead?",
                                "The lead will move to Archives and keep its history.",
                                "Archive",
                                () ->
                                        screen.write(
                                                "POST",
                                                path() + "/archive",
                                                version(lead),
                                                v ->
                                                        screen.host.jump(
                                                                "archived", screen.host.leadId))));
    }

    private void suppression(JSONObject lead, boolean block, String reason) {
        screen.write(
                "PATCH",
                path(),
                json(
                        "expectedVersion",
                        lead.optInt("version"),
                        "doNotContact",
                        block,
                        "suppressionReason",
                        reason),
                v -> screen.saved());
    }

    private void assignee(boolean unassigned, Consumer<String> choose) {
        List<String> ids = new ArrayList<>(), names = new ArrayList<>();
        if (unassigned) {
            ids.add(null);
            names.add("Unassigned");
        }
        assigneePage("/lead-assignees?limit=100", ids, names, choose);
    }

    private void assigneePage(
            String path, List<String> ids, List<String> names, Consumer<String> choose) {
        screen.get(
                path,
                p -> {
                    for (var m : objs(p, "items")) {
                        ids.add(first(m, "id", "uid"));
                        names.add(first(m, "name", "email", "id"));
                    }
                    String cursor = s(p, "nextCursor");
                    if (!cursor.isEmpty())
                        assigneePage(
                                query("/lead-assignees?limit=100", "cursor", cursor),
                                ids,
                                names,
                                choose);
                    else
                        screen.choices(
                                "Choose a workspace member", names, i -> choose.accept(ids.get(i)));
                });
    }

    private void tasks() {
        screen.list(
                path() + "/tasks?limit=25",
                "No reminders for this lead.",
                t -> {
                    screen.row(
                            s(t, "title"),
                            join(s(t, "state"), s(obj(t, "responsible"), "name"), date(t, "dueAt")),
                            () -> screen.host.jump("task", s(t, "id")));
                    if (!screen.host.demo
                            && screen.host.has("assignments:write")
                            && "Pending".equals(s(t, "state")))
                        screen.action(
                                "Assign reminder",
                                () ->
                                        assignee(
                                                false,
                                                id ->
                                                        screen.write(
                                                                "PATCH",
                                                                path()
                                                                        + "/tasks/"
                                                                        + s(t, "id")
                                                                        + "/assignment",
                                                                json(
                                                                        "recipientUid",
                                                                        id,
                                                                        "expectedVersion",
                                                                        t.optInt("version")),
                                                                v -> screen.saved())));
                });
    }

    private void timeline() {
        screen.list(
                path() + "/activities?limit=25",
                "No activity recorded.",
                a -> {
                    screen.row(
                            first(a, "notes", "outcome", "type"),
                            join(human(s(a, "type")), date(a, "createdAt"), s(a, "disposition")),
                            () -> screen.push(() -> activity(a)));
                });
    }

    private void activity(JSONObject a) {
        screen.show("Activity");
        screen.detail(join(human(s(a, "type")), date(a, "createdAt")));
        screen.row(first(a, "notes", "outcome", "type"), s(a, "disposition"), null);
        boolean author =
                screen.host.admin()
                        || s(obj(screen.host.profile, "identity"), "uid").equals(s(a, "actorUid"));
        if (!screen.host.demo && author && screen.host.has("activities:write"))
            screen.action("Correct entry", () -> screen.push(() -> correct(a)));
        var auto = obj(a, "autoReminder");
        String status = s(auto, "status");
        if (status.isEmpty() || List.of("Disabled", "NoAction").contains(status)) return;
        screen.section("Automatic reminder");
        screen.row(human(status), join(s(auto, "message"), date(auto, "dueAt")), null);
        if (screen.host.demo
                || !author
                || !screen.host.has("tasks:write")
                || !List.of("Pending", "Failed", "NeedsReview", "Scheduled").contains(status))
            return;
        if (status.equals("Failed"))
            screen.action("Retry reminder", () -> reminder(a, "retry", null));
        screen.action(
                "Set reminder time",
                () ->
                        screen.ask(
                                "Reminder title",
                                "Title",
                                first(auto, "title").isEmpty()
                                        ? "Follow up with this lead"
                                        : s(auto, "title"),
                                title -> {
                                    if (title.isBlank()) return;
                                    var now = LocalDateTime.now();
                                    new DatePickerDialog(
                                                    screen.host,
                                                    (v, y, m, d) ->
                                                            new TimePickerDialog(
                                                                            screen.host,
                                                                            (clock, h, min) -> {
                                                                                var zone =
                                                                                        ZoneId
                                                                                                .systemDefault();
                                                                                var due =
                                                                                        LocalDateTime
                                                                                                .of(
                                                                                                        y,
                                                                                                        m
                                                                                                                + 1,
                                                                                                        d,
                                                                                                        h,
                                                                                                        min)
                                                                                                .atZone(
                                                                                                        zone);
                                                                                reminder(
                                                                                        a,
                                                                                        "schedule",
                                                                                        json(
                                                                                                "title",
                                                                                                title,
                                                                                                "dueAt",
                                                                                                due.toInstant()
                                                                                                        .toString(),
                                                                                                "timezone",
                                                                                                zone
                                                                                                        .getId(),
                                                                                                "kind",
                                                                                                "outreach"));
                                                                            },
                                                                            now.getHour(),
                                                                            now.getMinute(),
                                                                            android.text.format
                                                                                    .DateFormat
                                                                                    .is24HourFormat(
                                                                                            screen.host))
                                                                    .show(),
                                                    now.getYear(),
                                                    now.getMonthValue() - 1,
                                                    now.getDayOfMonth())
                                            .show();
                                }));
        screen.action("Dismiss reminder", () -> reminder(a, "dismiss", null));
    }

    private void reminder(JSONObject a, String action, JSONObject task) {
        var body = json("expectedRevision", a.optInt("revision"), "action", action);
        if (task != null) put(body, "task", task);
        screen.write(
                "PATCH",
                "/activities/" + s(a, "id") + "/automatic-reminder",
                body,
                v -> screen.pop());
    }

    private void correct(JSONObject a) {
        screen.show("Correct entry");
        var note = screen.input("Notes", s(a, "notes"), true);
        var opts = obj(screen.host.fields, "values");
        boolean call = "call".equals(s(a, "type"));
        Spinner outcome =
                call
                        ? screen.choose("Call outcome", strings(opts, "outcome"), s(a, "outcome"))
                        : null;
        List<String> choices = new ArrayList<>(strings(opts, "disposition"));
        if (choices.isEmpty()) choices.add("None");
        var disposition = screen.choose("Disposition", choices, s(a, "disposition"));
        screen.primary(
                "Save correction",
                () -> {
                    var body =
                            json(
                                    "type",
                                    s(a, "type"),
                                    "notes",
                                    value(note),
                                    "disposition",
                                    selected(disposition),
                                    "expectedRevision",
                                    a.optInt("revision"));
                    if (outcome != null) put(body, "outcome", selected(outcome));
                    if (a.has("durationSeconds"))
                        put(body, "durationSeconds", a.optInt("durationSeconds"));
                    screen.write(
                            "POST",
                            "/activities/" + s(a, "id") + "/corrections",
                            body,
                            v -> {
                                screen.notice("Correction saved");
                                screen.open();
                            });
                });
    }

    private static final Map<String, String> TYPES =
            Map.ofEntries(
                    Map.entry("jpg", "image/jpeg"),
                    Map.entry("jpeg", "image/jpeg"),
                    Map.entry("png", "image/png"),
                    Map.entry("gif", "image/gif"),
                    Map.entry("webp", "image/webp"),
                    Map.entry("pdf", "application/pdf"),
                    Map.entry("txt", "text/plain"),
                    Map.entry("csv", "text/csv"),
                    Map.entry("doc", "application/msword"),
                    Map.entry("xls", "application/vnd.ms-excel"),
                    Map.entry("ppt", "application/vnd.ms-powerpoint"),
                    Map.entry(
                            "docx",
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
                    Map.entry("xlsx", WorkbookFiles.MIME),
                    Map.entry(
                            "pptx",
                            "application/vnd.openxmlformats-officedocument.presentationml.presentation"));

    private void files() {
        if (screen.host.demo || screen.host.has("leads:edit"))
            screen.primary(
                    "Add a file",
                    () -> screen.host.pick(TYPES.values().toArray(new String[0]), this::upload));
        screen.section("Files");
        if (screen.host.demo && !localFiles.isEmpty())
            for (var e : localFiles.entrySet()) {
                var f = e.getValue();
                screen.row(
                        f.name(),
                        android.text.format.Formatter.formatFileSize(screen.host, f.bytes().length),
                        () ->
                                screen.choices(
                                        f.name(),
                                        List.of("Save a copy", "Remove"),
                                        i -> {
                                            if (i == 0)
                                                screen.host.save(f.name(), f.mime(), f.bytes());
                                            else {
                                                localFiles.remove(e.getKey());
                                                screen.refresh();
                                            }
                                        }));
            }
        screen.list(
                path() + "/attachments?limit=30",
                localFiles.isEmpty() ? "No files attached." : "",
                r -> {
                    String id = s(r, "id");
                    screen.row(
                            s(r, "name"),
                            join(
                                    android.text.format.Formatter.formatFileSize(
                                            screen.host, r.optLong("size")),
                                    s(r, "state")),
                            () ->
                                    screen.push(
                                            () -> {
                                                screen.show(s(r, "name"));
                                                screen.detail(
                                                        join(s(r, "state"), date(r, "createdAt")));
                                                if (!screen.host.demo
                                                        && s(r, "state").equals("Ready"))
                                                    screen.primary(
                                                            "Save a copy",
                                                            () ->
                                                                    screen.host.file(
                                                                            id,
                                                                            null,
                                                                            screen.host.guard(
                                                                                    bytes ->
                                                                                            screen
                                                                                                    .host
                                                                                                    .save(
                                                                                                            s(
                                                                                                                    r,
                                                                                                                    "name"),
                                                                                                            s(
                                                                                                                    r,
                                                                                                                    "contentType"),
                                                                                                            bytes),
                                                                                    screen
                                                                                            ::error)));
                                                if (pending.containsKey(id))
                                                    screen.primary(
                                                            "Retry upload",
                                                            () -> send(id, pending.get(id)));
                                                if (!screen.host.demo
                                                        && screen.host.has("leads:edit"))
                                                    screen.action(
                                                            "Remove file",
                                                            () ->
                                                                    screen.confirm(
                                                                            "Remove this"
                                                                                + " attachment?",
                                                                            s(r, "name"),
                                                                            "Remove",
                                                                            () ->
                                                                                    screen.write(
                                                                                            "DELETE",
                                                                                            path()
                                                                                                    + "/attachments/"
                                                                                                    + id,
                                                                                            version(
                                                                                                    r),
                                                                                            v -> {
                                                                                                pending
                                                                                                        .remove(
                                                                                                                id);
                                                                                                screen
                                                                                                        .pop();
                                                                                            })));
                                            }));
                });
    }

    private void upload(Document file) {
        String name = file.name() == null ? "" : file.name();
        String mime = TYPES.get(name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT));
        if (mime == null || file.bytes().length < 1 || file.bytes().length > 8 * 1024 * 1024) {
            screen.error("Choose a supported document or image up to 8 MB.");
            return;
        }
        if (screen.host.demo) {
            localFiles.put(UUID.randomUUID().toString(), new Document(name, mime, file.bytes()));
            screen.refresh();
            return;
        }
        screen.write(
                "POST",
                path() + "/attachments",
                json("name", name, "contentType", mime, "size", file.bytes().length),
                r -> {
                    String id = s(r, "id");
                    pending.put(id, file);
                    send(id, file);
                });
    }

    private void send(String id, Document file) {
        screen.host.file(
                id,
                file.bytes(),
                screen.host.guard(
                        bytes -> {
                            pending.remove(id);
                            screen.notice("File uploaded");
                            screen.open();
                        },
                        error -> {
                            screen.refresh();
                            screen.error(error);
                        }));
    }
}
