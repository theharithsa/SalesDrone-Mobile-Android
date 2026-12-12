package com.salesdrone.app.ui;

import static com.salesdrone.app.ui.NativeWorkspace.*;

import android.widget.*;

import org.json.*;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Predicate;

final class WorkspaceImports {
    private final NativeWorkspace screen;
    private String filename, sourceJob = "", historyStatus = "";
    private List<WorkbookFiles.Sheet> sheets = List.of();

    WorkspaceImports(NativeWorkspace screen) {
        this.screen = screen;
    }

    void home() {
        screen.show("Imports & history");
        if (screen.host.demo || screen.host.has("imports:write")) {
            screen.primary(
                    "Choose a workbook",
                    () -> {
                        sourceJob = "";
                        pick();
                    });
            screen.action(
                    "Download CSV template",
                    () ->
                            screen.host.save(
                                    "SalesDrone-enquiry-template.csv",
                                    "text/csv",
                                    "Name,Phone,Email,Company,Enquiry date,Stage,Status,Comment\r\n"
                                            .getBytes(StandardCharsets.UTF_8)));
        }
        screen.section("Import history");
        if (screen.host.demo) {
            screen.detail(
                    "Workbook previews stay on this device. Sign in to review and apply imports.");
            return;
        }
        screen.action(
                "Filter history",
                () -> {
                    var choices =
                            List.of(
                                    "All",
                                    "Preparing",
                                    "Preview",
                                    "Importing",
                                    "Blocked",
                                    "Completed",
                                    "DetailsDeleted");
                    screen.choices(
                            "Import status",
                            choices,
                            i -> {
                                historyStatus = i == 0 ? "" : choices.get(i);
                                screen.refresh();
                            });
                });
        screen.list(
                "/imports?limit=20" + (historyStatus.isEmpty() ? "" : "&status=" + historyStatus),
                "No import jobs found.",
                j ->
                        screen.row(
                                first(j, "filename", "sheet"),
                                join(s(j, "status"), date(j, "createdAt")),
                                () -> job(s(j, "id"))));
    }

    private void pick() {
        screen.host.pick(
                new String[] {
                    WorkbookFiles.MIME,
                    "text/csv",
                    "text/plain",
                    "text/comma-separated-values",
                    "application/octet-stream",
                    "application/csv",
                    "application/vnd.ms-excel"
                },
                f -> {
                    filename = f.name();
                    WorkbookFiles.read(
                            screen,
                            f,
                            s -> {
                                sheets = s;
                                screen.push(this::selectSheet);
                            });
                });
    }

    private void selectSheet() {
        screen.show("Select worksheet");
        screen.detail(filename);
        for (var sheet : sheets)
            screen.row(
                    sheet.name(),
                    sheet.rows().size() + " rows",
                    () -> screen.push(() -> selectHeader(sheet)));
    }

    private void selectHeader(WorkbookFiles.Sheet sheet) {
        screen.show("Header row");
        screen.detail("Select the row containing column names.");
        for (int i = 0; i < Math.min(sheet.rows().size(), 30); i++) {
            int index = i;
            var row = sheet.rows().get(i);
            if (row.stream().anyMatch(v -> !v.isBlank()))
                screen.row(
                        "Row " + (i + 1),
                        String.join(" · ", row),
                        () -> screen.push(() -> mapping(sheet, index)));
        }
    }

    private static String normalized(String v) {
        return v.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private void mapping(WorkbookFiles.Sheet sheet, int header) {
        screen.show("Map columns");
        screen.detail(join(filename, sheet.name()));
        List<String> headings = sheet.rows().get(header);
        int count = sheet.rows().stream().skip(header).mapToInt(List::size).max().orElse(0);
        var keys =
                new ArrayList<>(
                        List.of(
                                "",
                                "@comment",
                                "name",
                                "phone",
                                "email",
                                "company",
                                "jobTitle",
                                "source",
                                "location",
                                "zone",
                                "enquiryDate",
                                "stage",
                                "legacyStatus",
                                "countryCode",
                                "website",
                                "leadId",
                                "leadVersion"));
        for (var f : LeadFields.custom(screen.host.fields))
            if (!f.optBoolean("deleted")) keys.add(s(f, "id"));
        if (screen.host.admin()) keys.add("@new");
        List<String> labels =
                keys.stream()
                        .map(
                                k ->
                                        switch (k) {
                                            case "" -> "Skip column";
                                            case "@comment" -> "Add timeline comment";
                                            case "@new" -> "Create a text field";
                                            case "leadId" -> "SalesDrone lead ID";
                                            case "leadVersion" -> "SalesDrone version";
                                            default -> LeadFields.label(screen.host.fields, k);
                                        })
                        .collect(java.util.stream.Collectors.toList());
        var mapping = new ArrayList<Spinner>();
        var names = new ArrayList<String>();
        for (int i = 0; i < count; i++) {
            String name = i < headings.size() ? headings.get(i) : "";
            if (name.isEmpty()) name = "Column " + (i + 1);
            names.add(name);
            String norm = normalized(name);
            int match = 0;
            for (int k = 2; k < keys.size(); k++)
                if (norm.equals(normalized(keys.get(k)))
                        || norm.equals(normalized(labels.get(k)))) {
                    match = k;
                    break;
                }
            if (match == 0) {
                String key =
                        switch (norm) {
                            case "contactno", "contactnumber", "mobileno", "mobile" -> "phone";
                            case "clientname", "customername" -> "name";
                            case "status" -> "legacyStatus";
                            case "salesdroneleadid" -> "leadId";
                            case "salesdroneversion" -> "leadVersion";
                            case "date" -> "enquiryDate";
                            default ->
                                    norm.matches(".*(comment|note|discussion|followup).*")
                                            ? "@comment"
                                            : "";
                        };
                match = Math.max(0, keys.indexOf(key));
            }
            mapping.add(screen.choose(name, labels, labels.get(match)));
        }
        var order = screen.choose("Date order", List.of("DMY", "MDY"), "DMY");
        var duplicate =
                screen.choose(
                        "Duplicate handling",
                        List.of("skip", "keep", "update"),
                        sourceJob.isEmpty() ? "skip" : "update");
        var statuses =
                new ArrayList<>(
                        List.of("none", "legacyStatus", "stage", "source", "zone", "location"));
        for (var f : LeadFields.custom(screen.host.fields))
            if (!f.optBoolean("deleted")) statuses.add(s(f, "id"));
        var target =
                screen.choose(
                        "Destination for workbook status",
                        statuses.stream()
                                .map(
                                        k ->
                                                k.equals("none")
                                                        ? "Ignore"
                                                        : LeadFields.label(screen.host.fields, k))
                                .collect(java.util.stream.Collectors.toList()),
                        LeadFields.label(screen.host.fields, "legacyStatus"));
        screen.primary(
                "Review mapped rows",
                () -> {
                    var fields = new ArrayList<String>();
                    var seen = new HashSet<String>();
                    var newFields = new JSONArray(LeadFields.custom(screen.host.fields));
                    boolean additions = false;
                    for (int i = 0; i < mapping.size(); i++) {
                        String k = keys.get(mapping.get(i).getSelectedItemPosition());
                        if (k.equals("@new")) {
                            k = "cf_" + UUID.randomUUID().toString().replace("-", "");
                            newFields.put(
                                    json(
                                            "id",
                                            k,
                                            "label",
                                            names.get(i),
                                            "type",
                                            "text",
                                            "options",
                                            new JSONArray(),
                                            "required",
                                            false,
                                            "deleted",
                                            false));
                            additions = true;
                        }
                        if (!k.isEmpty() && !k.equals("@comment") && !seen.add(k)) {
                            screen.error("Map each destination field once.");
                            return;
                        }
                        fields.add(k);
                    }
                    var rows = new JSONArray();
                    int blanks = 0;
                    var statusValues = new LinkedHashSet<String>();
                    var stageValues = new LinkedHashSet<String>();
                    for (int i = header + 1; i < sheet.rows().size(); i++) {
                        var r = sheet.rows().get(i);
                        if (r.stream().allMatch(String::isBlank)) {
                            blanks++;
                            continue;
                        }
                        var output = json("sourceRow", i + 1);
                        var comments = new JSONArray();
                        for (int j = 0; j < fields.size(); j++) {
                            String k = fields.get(j), v = j < r.size() ? r.get(j).trim() : "";
                            if (k.isEmpty()) continue;
                            if (v.startsWith("[FORMULA") || v.startsWith("[LINK")) {
                                screen.error(
                                        "Replace formulas and hyperlinks with literal values.");
                                return;
                            }
                            if (k.equals("@comment")) {
                                if (j >= 40) {
                                    screen.error("Move comment columns into the first 40 columns.");
                                    return;
                                }
                                if (!v.isEmpty())
                                    comments.put(
                                            json(
                                                    "sourceColumn",
                                                    names.get(j),
                                                    "sourceIndex",
                                                    j,
                                                    "notes",
                                                    v));
                            } else {
                                put(output, k, v);
                                if (!v.isEmpty() && k.equals("legacyStatus")) statusValues.add(v);
                                if (!v.isEmpty() && k.equals("stage")) stageValues.add(v);
                            }
                        }
                        put(output, "importComments", comments);
                        rows.put(output);
                    }
                    if (rows.length() == 0 || rows.length() > 5000) {
                        screen.error("Choose between 1 and 5,000 populated rows.");
                        return;
                    }
                    if (!seen.contains("leadId")
                            && (!seen.contains("name")
                                    || !seen.contains("phone") && !seen.contains("email"))) {
                        screen.error(
                                "Map a name and phone or email, or a SalesDrone lead ID for an"
                                        + " update.");
                        return;
                    }
                    var body =
                            json(
                                    "filename",
                                    filename,
                                    "sheet",
                                    sheet.name(),
                                    "rows",
                                    rows,
                                    "reviewed",
                                    true,
                                    "statusField",
                                    statuses.get(target.getSelectedItemPosition()),
                                    "dateOrder",
                                    selected(order),
                                    "duplicateMode",
                                    selected(duplicate),
                                    "blankRows",
                                    blanks);
                    if (!sourceJob.isEmpty()) put(body, "sourceImportId", sourceJob);
                    boolean create = additions;
                    screen.push(
                            () ->
                                    preview(
                                            body,
                                            statusValues,
                                            stageValues,
                                            create ? newFields : null));
                });
    }

    private void preview(
            JSONObject body, Set<String> statusValues, Set<String> stageValues, JSONArray custom) {
        screen.show("Workbook preview");
        var rows = objs(body, "rows");
        screen.detail(
                join(
                        filename,
                        rows.size() + " populated rows",
                        s(body, "duplicateMode") + " duplicates"));
        String target = s(body, "statusField");
        var statusMap = new LinkedHashMap<String, EditText>();
        if (!target.equals("none") && !statusValues.isEmpty()) {
            screen.section("Status mapping");
            for (String v : statusValues) statusMap.put(v, screen.input(v, v, false));
        }
        var stageMap = new LinkedHashMap<String, Spinner>();
        var stages = strings(obj(screen.host.fields, "values"), "stage");
        for (String v : stageValues)
            if (!stages.contains(v) && !stages.isEmpty())
                stageMap.put(v, screen.choose("Map stage “" + v + "”", stages, v));
        screen.section("Sample rows");
        for (var r : rows.subList(0, Math.min(8, rows.size())))
            screen.row(
                    first(r, "name", "leadId"),
                    join(
                            s(r, "phone"),
                            s(r, "email"),
                            s(r, "company"),
                            objs(r, "importComments").size() + " comments"),
                    null);
        if (screen.host.demo) {
            screen.detail("This preview uses your selected file. Sign in to create an import job.");
            return;
        }
        screen.primary(
                custom == null ? "Validate with workspace" : "Create fields and validate",
                () -> {
                    var aliases = json();
                    statusMap.forEach(
                            (v, e) -> {
                                if (!value(e).isEmpty()) put(aliases, v, value(e));
                            });
                    put(body, "statusMap", aliases);
                    for (var r : rows)
                        if (stageMap.containsKey(s(r, "stage")))
                            put(r, "stage", selected(stageMap.get(s(r, "stage"))));
                    Runnable submit =
                            () ->
                                    screen.write(
                                            "POST",
                                            "/imports/preview",
                                            body,
                                            v ->
                                                    advance(
                                                            v,
                                                            "plan",
                                                            j -> s(j, "status").equals("Preparing"),
                                                            j -> {
                                                                screen.open();
                                                                job(s(j, "id"));
                                                            }));
                    if (custom == null) submit.run();
                    else
                        screen.write(
                                "PATCH",
                                "/field-options",
                                json(
                                        "expectedVersion",
                                        screen.host.fields.optInt("version"),
                                        "values",
                                        obj(screen.host.fields, "values"),
                                        "customFields",
                                        custom),
                                v -> {
                                    screen.host.fields = v;
                                    submit.run();
                                });
                });
    }

    private void job(String id) {
        screen.push(
                () -> {
                    screen.show("Import details");
                    screen.get("/imports/" + id, this::jobDetails);
                });
    }

    private void jobDetails(JSONObject j) {
        String id = s(j, "id"), path = "/imports/" + id, status = s(j, "status");
        screen.detail(join(s(j, "filename"), s(j, "sheet")));
        screen.row(
                status, join(s(j, "total") + " rows", s(j, "pending") + " awaiting review"), null);
        for (String key :
                List.of(
                        "valid",
                        "invalid",
                        "imported",
                        "duplicates",
                        "failed",
                        "updated",
                        "skipped")) if (j.has(key)) screen.detail(human(key) + "  " + s(j, key));
        screen.action("Refresh status", screen::refresh);
        boolean can = screen.host.has("imports:write");
        if (can && status.equals("Preparing"))
            screen.primary(
                    "Continue validation",
                    () ->
                            advance(
                                    j,
                                    "plan",
                                    r -> s(r, "status").equals("Preparing"),
                                    v -> screen.refresh()));
        if (can && status.equals("Preview") && j.optInt("reviewOffset") < j.optInt("total"))
            screen.primary(
                    "Approve clear proposals",
                    () ->
                            advance(
                                    j,
                                    "review",
                                    r ->
                                            s(r, "status").equals("Preview")
                                                    && r.optInt("reviewOffset") < r.optInt("total"),
                                    v -> screen.refresh()));
        if (can
                && List.of("Preview", "Importing").contains(status)
                && j.optInt("pending") == 0
                && j.optInt("reviewOffset") >= j.optInt("total"))
            screen.primary(
                    "Apply reviewed changes",
                    () ->
                            screen.confirm(
                                    "Apply these changes?",
                                    s(j, "filename") + " will update the reviewed leads.",
                                    "Apply",
                                    () ->
                                            advance(
                                                    j,
                                                    "commit",
                                                    r ->
                                                            List.of("Preview", "Importing")
                                                                    .contains(s(r, "status")),
                                                    v -> screen.refresh())));
        if (can && List.of("Preview", "Blocked", "Importing").contains(status))
            screen.action(
                    "Refresh remaining matches",
                    () ->
                            screen.write(
                                    "POST",
                                    path + "/refresh",
                                    version(j),
                                    v ->
                                            advance(
                                                    v,
                                                    "plan",
                                                    r -> s(r, "status").equals("Preparing"),
                                                    x -> screen.refresh())));
        if (!status.equals("DetailsDeleted")) {
            screen.action(
                    "Review rows",
                    () ->
                            screen.push(
                                    () -> {
                                        screen.show("Review import rows");
                                        screen.list(
                                                path + "/rows?limit=10",
                                                "No retained rows.",
                                                r ->
                                                        screen.row(
                                                                first(obj(r, "row"), "name")
                                                                                .isEmpty()
                                                                        ? "Row " + s(r, "sourceRow")
                                                                        : s(obj(r, "row"), "name"),
                                                                join(
                                                                        first(
                                                                                r,
                                                                                "outcome",
                                                                                "classification"),
                                                                        first(
                                                                                r, "error",
                                                                                "reason")),
                                                                () ->
                                                                        screen.push(
                                                                                () ->
                                                                                        decision(
                                                                                                j,
                                                                                                r))));
                                    }));
            screen.action(
                    "Export results", () -> report(path, "", new JSONArray(), new HashSet<>()));
            if (can && status.equals("Completed"))
                screen.action(
                        "Update from another workbook",
                        () -> {
                            sourceJob = id;
                            pick();
                        });
            if (screen.host.admin())
                screen.action(
                        "Delete retained import details",
                        () ->
                                screen.confirm(
                                        "Delete retained import details?",
                                        "Saved leads keep their history. Unfinished work on this"
                                                + " import will stop.",
                                        "Delete details",
                                        () -> delete(j)));
        }
    }

    private void advance(
            JSONObject job,
            String operation,
            Predicate<JSONObject> more,
            java.util.function.Consumer<JSONObject> done) {
        if (!more.test(job)) {
            done.accept(job);
            return;
        }
        screen.write(
                "POST",
                "/imports/" + s(job, "id") + "/" + operation,
                version(job),
                v -> {
                    if (v.optInt("version") == job.optInt("version") && more.test(v)) {
                        screen.error("The job stopped progressing. Refresh its status.");
                        return;
                    }
                    advance(v, operation, more, done);
                });
    }

    private void delete(JSONObject j) {
        screen.write(
                "DELETE",
                "/imports/" + s(j, "id"),
                json(
                        "expectedVersion",
                        j.optInt("version"),
                        "confirmation",
                        "DELETE IMPORT DETAILS"),
                v -> {
                    if ("Deleting".equals(s(v, "status"))
                            && v.optInt("version") != j.optInt("version")) delete(v);
                    else screen.refresh();
                });
    }

    private void report(String path, String cursor, JSONArray records, Set<String> seen) {
        screen.get(
                path
                        + "/report?limit=10"
                        + (cursor.isEmpty() ? "" : "&cursor=" + android.net.Uri.encode(cursor)),
                p -> {
                    for (var r : objs(p, "items")) records.put(r);
                    if (records.length() > 5000) {
                        screen.error("The report exceeds 5,000 rows.");
                        return;
                    }
                    String next = s(p, "nextCursor");
                    if (!next.isEmpty()) {
                        if (!seen.add(next)) {
                            screen.error("Report pagination stopped.");
                            return;
                        }
                        report(path, next, records, seen);
                    } else
                        screen.host.save(
                                "SalesDrone-import-results.json",
                                "application/json",
                                records.toString().getBytes(StandardCharsets.UTF_8));
                });
    }

    private void decision(JSONObject job, JSONObject row) {
        screen.show("Review row " + s(row, "sourceRow"));
        screen.detail(join(s(row, "classification"), first(row, "error", "reason")));
        var item = obj(row, "row");
        screen.row(first(item, "name", "company"), join(s(item, "phone"), s(item, "email")), null);
        Map<String, CheckBox> incoming = new LinkedHashMap<>(), clear = new LinkedHashMap<>();
        for (String key : List.of("changes", "commentChanges"))
            for (var c : objs(row, key)) {
                String k = (key.equals("commentChanges") ? "comment:" : "") + s(c, "key");
                incoming.put(
                        k,
                        screen.check(
                                "Use " + first(c, "label", "sourceColumn", "key"),
                                row.has("incomingFields")
                                        ? strings(row, "incomingFields").contains(k)
                                        : !c.optBoolean("conflict")));
                screen.detail(
                        join(
                                "Saved value · " + s(c, "current"),
                                "Workbook value · " + s(c, "incoming")));
            }
        for (String k : strings(row, "clearableFields"))
            clear.put(k, screen.check("Clear " + k, strings(row, "clearFields").contains(k)));
        if (!screen.host.has("imports:write")
                || !s(job, "status").equals("Preview")
                || !s(row, "outcome").isEmpty()) return;
        String path = "/imports/" + s(job, "id") + "/rows/" + row.optInt("index");
        java.util.function.BiConsumer<String, String> submit =
                (action, id) -> {
                    var b =
                            json(
                                    "action",
                                    action,
                                    "expectedVersion",
                                    job.optInt("version"),
                                    "incomingFields",
                                    WorkspaceAdmin.checked(incoming),
                                    "clearFields",
                                    WorkspaceAdmin.checked(clear));
                    if (id != null) put(b, "leadId", id);
                    screen.write(
                            "PATCH",
                            path,
                            b,
                            v -> {
                                screen.notice("Row decision saved");
                                screen.open();
                                job(s(job, "id"));
                            });
                };
        String kind = s(row, "classification");
        if (List.of("New", "Update", "Unchanged", "Duplicate").contains(kind))
            screen.primary("Accept selected changes", () -> submit.accept("accept", null));
        for (var c : objs(row, "candidates"))
            screen.row(
                    first(c, "name", "company"),
                    join(s(c, "phone"), s(c, "email")),
                    () ->
                            screen.confirm(
                                    "Use this matching lead?",
                                    s(c, "name"),
                                    "Match",
                                    () -> submit.accept("match", s(c, "id"))));
        if (kind.equals("Conflict"))
            screen.action("Create a separate lead", () -> submit.accept("create", null));
        screen.action("Skip row", () -> submit.accept("skip", null));
    }
}
