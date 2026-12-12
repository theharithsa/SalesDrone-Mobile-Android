package com.salesdrone.app.ui;

import static com.salesdrone.app.ui.NativeWorkspace.*;

import android.app.DatePickerDialog;
import android.widget.*;

import org.json.*;

import java.time.*;
import java.util.*;

final class WorkspaceReports {
    private final NativeWorkspace screen;
    private JSONObject criteria = json();
    private final Map<String, JSONObject> marked = new LinkedHashMap<>();
    private boolean selecting;
    private String period = "30";
    private LocalDate from = LocalDate.now().minusDays(29), to = LocalDate.now();

    WorkspaceReports(NativeWorkspace screen) {
        this.screen = screen;
    }

    static List<String> columns(JSONObject f) {
        List<String> names =
                new ArrayList<>(
                        List.of(
                                "name",
                                "company",
                                "jobTitle",
                                "phone",
                                "email",
                                "source",
                                "stage",
                                "location",
                                "zone",
                                "enquiryDate",
                                "legacyStatus",
                                "initialDiscussion",
                                "comments",
                                "latestComment",
                                "assignedToUid",
                                "tags",
                                "website",
                                "lastCallOutcome",
                                "lastContactAt",
                                "doNotContact",
                                "needsReview",
                                "createdAt",
                                "updatedAt",
                                "followUp1",
                                "followUp2",
                                "followUp3",
                                "followUp4",
                                "originalPhone",
                                "originalEnquiryDate",
                                "serial",
                                "countryCode"));
        names.removeIf(k -> !LeadFields.visible(f, k));
        for (var field : LeadFields.custom(f))
            if (!field.optBoolean("deleted")) names.add(s(field, "id"));
        return LeadFields.ordered(f, names);
    }

    private List<String> labels(List<String> cols) {
        List<String> a = new ArrayList<>();
        for (String k : cols) a.add(LeadFields.label(screen.host.fields, k));
        return a;
    }

    private void filterDialog() {
        screen.show("Filter leads");
        var fields = screen.host.fields;
        List<String> cols =
                new ArrayList<>(List.of("name", "company", "phone", "email", "location", "zone"));
        cols.removeIf(k -> !LeadFields.visible(fields, k));
        List<String> ls = labels(cols);
        cols.add(0, "all");
        ls.add(0, "All fields");
        var field =
                screen.choose(
                        "Search in", ls, ls.get(Math.max(0, cols.indexOf(s(criteria, "field")))));
        var search = screen.input("Search", s(criteria, "search"), false);
        var stages = new ArrayList<>(strings(obj(fields, "values"), "stage"));
        stages.add(0, "Any stage");
        var stage = screen.choose("Sales stage", stages, s(criteria, "stage"));
        var sources = new ArrayList<>(strings(obj(fields, "values"), "source"));
        sources.add(0, "Any source");
        var source = screen.choose("Enquiry source", sources, s(criteria, "source"));
        java.util.function.Consumer<JSONObject> render =
                r -> {
                    List<String> ids = new ArrayList<>(List.of("", "__unassigned__")),
                            names = new ArrayList<>(List.of("Anyone", "Unassigned"));
                    for (var m : objs(r, "items")) {
                        ids.add(first(m, "id", "uid"));
                        names.add(first(m, "name", "email", "id"));
                    }
                    var who =
                            screen.host.admin() || screen.host.demo
                                    ? screen.choose(
                                            "Assigned to",
                                            names,
                                            names.get(
                                                    Math.max(
                                                            0,
                                                            ids.indexOf(
                                                                    s(criteria, "assignedToUid")))))
                                    : null;
                    var filters = new ArrayList<>(objs(criteria, "filters"));
                    screen.section("Column filters");
                    List<JSONObject> draft = new ArrayList<>(filters);
                    for (var f : filters) {
                        var c =
                                screen.check(
                                        LeadFields.label(fields, s(f, "field"))
                                                + " · "
                                                + (s(f, "op").equals("empty")
                                                        ? "Is empty"
                                                        : s(f, "value")),
                                        true);
                        c.setOnCheckedChangeListener(
                                (v, on) -> {
                                    if (on) draft.add(f);
                                    else draft.remove(f);
                                });
                    }
                    var filterKeys =
                            new ArrayList<>(
                                    List.of(
                                            "serial",
                                            "source",
                                            "name",
                                            "phone",
                                            "email",
                                            "company",
                                            "location",
                                            "zone",
                                            "enquiryDate",
                                            "legacyStatus",
                                            "stage",
                                            "initialDiscussion",
                                            "followUp1",
                                            "followUp2",
                                            "followUp3",
                                            "followUp4",
                                            "comments",
                                            "latestComment",
                                            "assignedToUid",
                                            "lastCallOutcome",
                                            "lastContactAt",
                                            "doNotContact",
                                            "needsReview"));
                    filterKeys.removeIf(k -> !LeadFields.visible(fields, k));
                    for (var cf : LeadFields.custom(fields))
                        if (!cf.optBoolean("deleted")) filterKeys.add(s(cf, "id"));
                    var filterLabels = labels(filterKeys);
                    filterLabels.add(0, "None");
                    filterKeys.add(0, "");
                    var fc = screen.choose("Additional column", filterLabels, "None");
                    var operators =
                            List.of(
                                    "equals",
                                    "contains",
                                    "startsWith",
                                    "empty",
                                    "notEmpty",
                                    "before",
                                    "after");
                    var op =
                            screen.choose(
                                    "Condition",
                                    List.of(
                                            "Equals",
                                            "Contains",
                                            "Starts with",
                                            "Is empty",
                                            "Has a value",
                                            "Before date",
                                            "After date"),
                                    "Equals");
                    var fv = screen.input("Column value", "", false);
                    screen.primary(
                            "Apply filters",
                            () -> {
                                var next = json();
                                if (!value(search).isEmpty()) {
                                    put(next, "field", cols.get(field.getSelectedItemPosition()));
                                    put(next, "search", value(search));
                                }
                                if (stage.getSelectedItemPosition() > 0)
                                    put(next, "stage", selected(stage));
                                if (source.getSelectedItemPosition() > 0)
                                    put(next, "source", selected(source));
                                if (who != null && who.getSelectedItemPosition() > 0)
                                    put(
                                            next,
                                            "assignedToUid",
                                            ids.get(who.getSelectedItemPosition()));
                                var conditions = new JSONArray(draft);
                                if (fc.getSelectedItemPosition() > 0)
                                    conditions.put(
                                            json(
                                                    "field",
                                                    filterKeys.get(fc.getSelectedItemPosition()),
                                                    "op",
                                                    operators.get(op.getSelectedItemPosition()),
                                                    "value",
                                                    value(fv)));
                                if (conditions.length() > 0) put(next, "filters", conditions);
                                criteria = next;
                                marked.clear();
                                screen.clean();
                                screen.pop();
                            });
                    screen.action(
                            "Clear filters",
                            () -> {
                                criteria = json();
                                marked.clear();
                                screen.clean();
                                screen.pop();
                            });
                };
        if (screen.host.admin() || screen.host.demo)
            loadAssignees("/lead-assignees?limit=100", new JSONArray(), render);
        else render.accept(json());
    }

    private void loadAssignees(
            String path, JSONArray items, java.util.function.Consumer<JSONObject> done) {
        screen.get(
                path,
                p -> {
                    for (var m : objs(p, "items"))
                        if (m.optBoolean("eligible", true) && m.optBoolean("active", true))
                            items.put(m);
                    String next = s(p, "nextCursor");
                    if (next.isEmpty()) done.accept(json("items", items));
                    else
                        loadAssignees(
                                query("/lead-assignees?limit=100", "cursor", next), items, done);
                });
    }

    void worksheet() {
        screen.show("Lead worksheet");
        screen.action("Filter leads", () -> screen.push(this::filterDialog));
        if (criteria.length() > 0) screen.detail("Filtered lead list");
        if (screen.host.feature("export"))
            screen.action("Export workbook", () -> screen.push(this::export));
        if (!screen.host.demo && screen.host.has("leads:edit"))
            screen.action(
                    selecting ? "Finish selection" : "Select leads to edit",
                    () -> {
                        selecting = !selecting;
                        marked.clear();
                        screen.refresh();
                    });
        if (selecting)
            screen.primary(
                    "Review selected leads",
                    () -> {
                        if (marked.isEmpty()) screen.notice("Select at least one lead");
                        else screen.push(this::batch);
                    });
        screen.section("Leads");
        String path = "/leads?limit=25";
        for (String k : keys(criteria)) path = query(path, k, s(criteria, k));
        worksheetPage(path);
    }

    private void worksheetPage(String path) {
        screen.get(
                path,
                p -> {
                    List<JSONObject> rows = objs(p, "items");
                    if (rows.isEmpty()) screen.detail("No leads match these filters.");
                    Runnable display =
                            () -> {
                                for (var l : rows) {
                                    String id = s(l, "id");
                                    if (selecting) {
                                        var c =
                                                screen.check(
                                                        first(l, "name", "company"),
                                                        marked.containsKey(id));
                                        c.setOnCheckedChangeListener(
                                                (b, on) -> {
                                                    if (on && marked.size() >= 25) {
                                                        b.setChecked(false);
                                                        screen.notice("Select up to 25 leads");
                                                    } else if (on) marked.put(id, l);
                                                    else marked.remove(id);
                                                });
                                    } else screen.lead(l);
                                    String extra =
                                            join(
                                                    s(l, "location"),
                                                    s(l, "latestComment"),
                                                    s(l, "scoreLabel"));
                                    if (!extra.isEmpty()) screen.detail(extra);
                                }
                                String next = s(p, "nextCursor");
                                if (!next.isEmpty())
                                    screen.action(
                                            "Next page",
                                            () ->
                                                    screen.push(
                                                            () -> {
                                                                screen.show("Lead worksheet");
                                                                worksheetPage(
                                                                        query(
                                                                                path.split(
                                                                                                "&cursor=")[
                                                                                        0],
                                                                                "cursor",
                                                                                next));
                                                            }));
                            };
                    if (rows.isEmpty() || screen.host.demo || !screen.host.feature("intelligence"))
                        display.run();
                    else {
                        List<String> ids = new ArrayList<>();
                        for (var l : rows) ids.add(s(l, "id"));
                        display.run();
                        screen.get(
                                query("/lead-scores", "ids", String.join(",", ids)),
                                scores -> {
                                    var items = objs(scores, "items");
                                    for (var sc : items)
                                        if (!sc.isNull("score"))
                                            screen.row(
                                                    first(sc, "band", "status")
                                                            + " · "
                                                            + s(sc, "score"),
                                                    rows.stream()
                                                            .filter(
                                                                    r ->
                                                                            s(r, "id")
                                                                                    .equals(
                                                                                            s(
                                                                                                    sc,
                                                                                                    "leadId")))
                                                            .map(r -> s(r, "name"))
                                                            .findFirst()
                                                            .orElse("Lead score"),
                                                    () ->
                                                            screen.host.jump(
                                                                    "lead", s(sc, "leadId")));
                                });
                    }
                });
    }

    private void batch() {
        screen.show("Bulk edit");
        screen.detail(marked.size() + " selected leads");
        var editable =
                new ArrayList<>(
                        List.of(
                                "stage",
                                "source",
                                "company",
                                "jobTitle",
                                "location",
                                "zone",
                                "legacyStatus",
                                "tags"));
        for (var f : LeadFields.custom(screen.host.fields))
            if (!f.optBoolean("deleted")) editable.add(s(f, "id"));
        var values = new LinkedHashMap<String, EditText>();
        var checked = new LinkedHashMap<String, CheckBox>();
        for (String k : editable) {
            var check = screen.check("Change " + LeadFields.label(screen.host.fields, k), false);
            var value = screen.w.input("", false);
            screen.w.add(screen.content, value, 0);
            value.setVisibility(android.view.View.GONE);
            check.setOnCheckedChangeListener(
                    (v, on) ->
                            value.setVisibility(
                                    on ? android.view.View.VISIBLE : android.view.View.GONE));
            values.put(k, value);
            checked.put(k, check);
        }
        Runnable actions = () -> batchSubmit(editable, checked, values, null, null);
        if (!screen.host.has("assignments:write")) {
            screen.primary("Preview changes", actions);
            return;
        }
        loadAssignees(
                "/lead-assignees?limit=100",
                new JSONArray(),
                p -> {
                    List<String> ids = new ArrayList<>(List.of("", "")),
                            names = new ArrayList<>(List.of("Keep current owner", "Unassigned"));
                    for (var m : objs(p, "items")) {
                        ids.add(first(m, "id", "uid"));
                        names.add(first(m, "name", "email"));
                    }
                    var assignee = screen.choose("Assignment", names, names.get(0));
                    screen.primary(
                            "Preview changes",
                            () -> batchSubmit(editable, checked, values, assignee, ids));
                });
    }

    private void batchSubmit(
            List<String> fields,
            Map<String, CheckBox> checked,
            Map<String, EditText> values,
            Spinner who,
            List<String> ids) {
        var changes = json();
        var custom = json();
        for (String k : fields) {
            if (!checked.get(k).isChecked()) continue;
            String v = value(values.get(k));
            Object val = v;
            if (k.equals("tags")) val = new JSONArray(lines(v));
            if (k.startsWith("cf_")) {
                JSONObject f =
                        LeadFields.custom(screen.host.fields).stream()
                                .filter(x -> s(x, "id").equals(k))
                                .findFirst()
                                .orElse(json());
                try {
                    val =
                            switch (s(f, "type")) {
                                case "number" -> v.isEmpty() ? null : Double.valueOf(v);
                                case "checkbox" -> v.isEmpty() ? null : Boolean.valueOf(v);
                                case "multiSelect" -> new JSONArray(lines(v));
                                default -> v.isEmpty() ? null : v;
                            };
                } catch (NumberFormatException e) {
                    screen.error("Enter a number for " + s(f, "label"));
                    return;
                }
                put(custom, k, val);
            } else put(changes, k, val);
        }
        if (custom.length() > 0) put(changes, "customFields", custom);
        var items = new JSONArray();
        for (var l : marked.values())
            items.put(json("id", s(l, "id"), "expectedVersion", l.optInt("version")));
        var body = json("items", items, "changes", changes);
        if (who != null && who.getSelectedItemPosition() > 0)
            put(
                    body,
                    "assignedToUid",
                    who.getSelectedItemPosition() == 1
                            ? null
                            : ids.get(who.getSelectedItemPosition()));
        screen.write(
                "POST",
                "/leads/batch/preview",
                body,
                preview ->
                        screen.push(
                                () -> {
                                    screen.show("Review bulk changes");
                                    screen.detail(
                                            preview.optInt("changedCount")
                                                    + " of "
                                                    + preview.optInt("count")
                                                    + " leads will change.");
                                    for (var row : objs(preview, "items")) {
                                        screen.section(first(row, "name", "id"));
                                        var before = obj(row, "before");
                                        var after = obj(row, "after");
                                        if (!row.optBoolean("changed")) screen.detail("No changes");
                                        for (String key : keys(after))
                                            screen.row(
                                                    LeadFields.label(screen.host.fields, key),
                                                    s(before, key) + " → " + s(after, key),
                                                    null);
                                    }
                                    if (body.has("assignedToUid"))
                                        screen.detail(
                                                "Reassignment cancels pending tasks and notifies"
                                                    + " the new assignee.");
                                    if (preview.optInt("changedCount") > 0)
                                        screen.primary(
                                                "Apply reviewed changes",
                                                () ->
                                                        screen.write(
                                                                "POST",
                                                                "/leads/batch",
                                                                body,
                                                                r -> {
                                                                    selecting = false;
                                                                    marked.clear();
                                                                    screen.notice(
                                                                            r.optInt("changedCount")
                                                                                    + " leads"
                                                                                    + " updated");
                                                                    screen.open();
                                                                }));
                                }));
    }

    static List<String> lines(String text) {
        var result = new ArrayList<String>();
        for (String v : text.split("[,\\n]")) if (!v.isBlank()) result.add(v.trim());
        return result;
    }

    private void export() {
        screen.show("Export workbook");
        List<String> cols = columns(screen.host.fields);
        var allowed =
                List.of(
                        "name",
                        "phone",
                        "email",
                        "company",
                        "source",
                        "location",
                        "zone",
                        "enquiryDate",
                        "legacyStatus",
                        "stage",
                        "assignedToUid",
                        "latestComment",
                        "comments",
                        "lastCallOutcome",
                        "lastContactAt",
                        "doNotContact",
                        "needsReview",
                        "createdAt");
        cols.removeIf(k -> !k.startsWith("cf_") && !allowed.contains(k));
        Map<String, CheckBox> chosen = new LinkedHashMap<>();
        var comments = screen.check("Include comment history", true);
        screen.section("Workbook columns");
        for (String k : cols)
            chosen.put(
                    k,
                    screen.check(
                            LeadFields.label(screen.host.fields, k),
                            List.of(
                                            "name",
                                            "phone",
                                            "company",
                                            "location",
                                            "zone",
                                            "stage",
                                            "latestComment")
                                    .contains(k)));
        screen.primary(
                "Save workbook",
                () -> {
                    var keys = new ArrayList<String>();
                    for (String k : cols) if (chosen.get(k).isChecked()) keys.add(k);
                    if (keys.isEmpty()) {
                        screen.error("Select at least one column.");
                        return;
                    }
                    var body = copy(criteria);
                    put(body, "columns", new JSONArray(keys));
                    put(body, "includeComments", comments.isChecked());
                    var sheets = new LinkedHashMap<String, List<List<String>>>();
                    var header = labels(keys);
                    header.add("SalesDrone lead ID");
                    header.add("SalesDrone version");
                    sheets.put("Leads", new ArrayList<>(List.of(header)));
                    if (comments.isChecked())
                        sheets.put(
                                "Comments",
                                new ArrayList<>(List.of(List.of("Lead", "Created", "Comment"))));
                    exportPage(body, sheets, new HashSet<>(), new HashSet<>(), -1);
                });
    }

    private void exportPage(
            JSONObject body,
            Map<String, List<List<String>>> sheets,
            Set<String> ids,
            Set<String> cursors,
            int version) {
        screen.write(
                "POST",
                "/leads/export",
                body,
                p -> {
                    int current = p.optInt("policyVersion");
                    if (version >= 0 && version != current) {
                        screen.error("Export permissions changed. Start the workbook again.");
                        return;
                    }
                    for (var r : objs(p, "rows")) {
                        if (!ids.add(s(r, "id")) || ids.size() > 10000) {
                            screen.error(
                                    "The list changed or exceeds 10,000 leads. Narrow the filters"
                                        + " and retry.");
                            return;
                        }
                        var row = strings(r, "values");
                        row.add(s(r, "id"));
                        row.add(s(r, "version"));
                        sheets.get("Leads").add(row);
                    }
                    if (sheets.containsKey("Comments"))
                        for (var c : objs(p, "comments")) {
                            if (sheets.get("Comments").size() > 10000) {
                                screen.error("Narrow the filters to export fewer comments.");
                                return;
                            }
                            sheets.get("Comments")
                                    .add(
                                            List.of(
                                                    s(c, "leadName"),
                                                    s(c, "createdAt"),
                                                    s(c, "text")));
                        }
                    String next = s(p, "nextCursor");
                    if (!next.isEmpty()) {
                        if (!cursors.add(next)) {
                            screen.error("The lead list changed during export.");
                            return;
                        }
                        put(body, "cursor", next);
                        exportPage(body, sheets, ids, cursors, current);
                        return;
                    }
                    WorkbookFiles.generate(
                            screen,
                            sheets,
                            "SalesDrone-"
                                    + (screen.host.demo ? "demo-" : "")
                                    + "leads-"
                                    + LocalDate.now()
                                    + ".xlsx");
                });
    }

    void dashboard() {
        screen.show("Pipeline report");
        screen.get(
                "/dashboard",
                p -> {
                    JSONObject facts = obj(p, "facts"),
                            coverage = obj(p, "coverage"),
                            viz = obj(p, "visualization");
                    screen.row(
                            "Active leads",
                            s(coverage, "totalLeads"),
                            () -> leadList("Active leads", "/leads?limit=25"));
                    screen.row(
                            "Pending reminders",
                            s(facts, "pendingTasks"),
                            () -> screen.host.jump("tasks", ""));
                    String label = s(viz, "label");
                    screen.section(label.isEmpty() ? "Sales stage" : label);
                    groups(objs(viz, "groups"), s(viz, "field"));
                    if (!screen.host.demo)
                        screen.action(
                                "Change grouping",
                                () -> {
                                    List<JSONObject> opts = objs(viz, "availableFields");
                                    var labels = new ArrayList<>(List.of("Automatic"));
                                    for (var o : opts) labels.add(s(o, "label"));
                                    screen.choices(
                                            "Group leads by",
                                            labels,
                                            i ->
                                                    screen.write(
                                                            "PATCH",
                                                            "/me",
                                                            json(
                                                                    "dashboardField",
                                                                    i == 0
                                                                            ? "auto"
                                                                            : s(
                                                                                    opts.get(i - 1),
                                                                                    "field")),
                                                            v -> screen.refresh()));
                                });
                    for (String group :
                            List.of(
                                    "workload",
                                    "sectors",
                                    "cities",
                                    "outcomes",
                                    "scoreDistribution"))
                        if (!objs(p, group).isEmpty()) {
                            screen.section(human(group));
                            groups(objs(p, group), "");
                        }
                    for (String key : keys(facts))
                        if (!"pendingTasks".equals(key))
                            screen.row(human(key), s(facts, key), null);
                    trend(p, "newLeads", "calls");
                    for (var l : objs(p, "priority")) screen.lead(l);
                    for (var t : objs(p, "tasks"))
                        screen.row(
                                first(t, "title", "name"),
                                date(t, "dueAt"),
                                () -> screen.host.jump("task", s(t, "id")));
                    if (!screen.host.demo && p.optBoolean("intelligenceEnabled")) {
                        Runnable briefing =
                                () ->
                                        screen.write(
                                                "POST",
                                                "/dashboard/insights",
                                                json(),
                                                v -> {
                                                    screen.section("Sales briefing");
                                                    JSONObject b =
                                                            v.has("briefing")
                                                                    ? obj(v, "briefing")
                                                                    : v;
                                                    screen.detail(
                                                            first(
                                                                    b,
                                                                    "headline",
                                                                    "summary",
                                                                    "text"));
                                                    for (var i : objs(b, "insights")) {
                                                        screen.row(
                                                                s(i, "title"),
                                                                s(i, "detail"),
                                                                null);
                                                        for (String id : strings(i, "leadIds"))
                                                            screen.action(
                                                                    "Open lead",
                                                                    () ->
                                                                            screen.host.jump(
                                                                                    "lead", id));
                                                        for (String id : strings(i, "taskIds"))
                                                            screen.action(
                                                                    "Open reminder",
                                                                    () ->
                                                                            screen.host.jump(
                                                                                    "task", id));
                                                    }
                                                });
                        screen.action("Get insights", briefing);
                        if ("automatic".equals(s(p, "insightMode"))) briefing.run();
                    }
                });
    }

    private void groups(List<JSONObject> groups, String field) {
        int max = groups.stream().mapToInt(v -> v.optInt("value")).max().orElse(1);
        for (var g : groups) {
            String label = s(g, "label");
            screen.metric(
                    label,
                    g.optInt("value"),
                    max,
                    field.isEmpty() || !g.optBoolean("filterable", true)
                            ? null
                            : () ->
                                    leadList(
                                            label,
                                            query(
                                                    "/leads?limit=25",
                                                    "filters",
                                                    new JSONArray()
                                                            .put(
                                                                    json(
                                                                            "field",
                                                                            field,
                                                                            "op",
                                                                            g.optBoolean("empty")
                                                                                    ? "empty"
                                                                                    : "equals",
                                                                            "value",
                                                                            label))
                                                            .toString())));
        }
    }

    private void leadList(String title, String path) {
        screen.push(
                () -> {
                    screen.show(title);
                    screen.list(path, "No matching leads.", screen::lead);
                });
    }

    private void trend(JSONObject p, String first, String second) {
        if (objs(p, "trend").isEmpty()) return;
        screen.action(
                "Activity by day",
                () ->
                        screen.push(
                                () -> {
                                    screen.show("Activity by day");
                                    for (var day : objs(p, "trend"))
                                        screen.row(
                                                s(day, "date"),
                                                join(
                                                        s(day, first)
                                                                + " "
                                                                + human(first)
                                                                        .toLowerCase(Locale.ROOT),
                                                        s(day, second)
                                                                + " "
                                                                + human(second)
                                                                        .toLowerCase(Locale.ROOT)),
                                                null);
                                }));
    }

    void team() {
        screen.show("Team");
        screen.action(
                period.equals("custom") ? from + " – " + to : "Last " + period + " days",
                () ->
                        screen.choices(
                                "Reporting period",
                                List.of("7 days", "30 days", "90 days", "Custom dates"),
                                i -> {
                                    if (i < 3) {
                                        period = List.of("7", "30", "90").get(i);
                                        screen.refresh();
                                    } else
                                        chooseDate(
                                                from,
                                                a ->
                                                        chooseDate(
                                                                to,
                                                                b -> {
                                                                    if (b.isBefore(a)
                                                                            || b.isAfter(
                                                                                    a.plusDays(
                                                                                            89))) {
                                                                        screen.error(
                                                                                "Choose a date"
                                                                                    + " range of up"
                                                                                    + " to 90"
                                                                                    + " days.");
                                                                        return;
                                                                    }
                                                                    from = a;
                                                                    to = b;
                                                                    period = "custom";
                                                                    screen.refresh();
                                                                }));
                                }));
        String query =
                period.equals("custom")
                        ? "from="
                                + new java.time.format.DateTimeFormatterBuilder()
                                        .appendInstant(3)
                                        .toFormatter()
                                        .format(from.atStartOfDay(ZoneOffset.UTC).toInstant())
                                + "&to="
                                + to.plusDays(1)
                                        .atStartOfDay(ZoneOffset.UTC)
                                        .toInstant()
                                        .minusMillis(1)
                        : "days=" + period;
        screen.get(
                "/team?" + query,
                p -> {
                    screen.section("Team members");
                    for (var m : objs(p, "members"))
                        screen.row(
                                first(m, "name", "email"),
                                join(
                                        s(m, "assigned") + " leads",
                                        s(m, "pending") + " pending",
                                        s(m, "comments") + " comments"),
                                () -> screen.push(() -> member(m, query)));
                    if (p.has("unassigned"))
                        screen.row(
                                "Unassigned leads",
                                s(p, "unassigned"),
                                () ->
                                        leadList(
                                                "Unassigned",
                                                query(
                                                        "/leads?limit=25",
                                                        "assignedToUid",
                                                        "__unassigned__")));
                    trend(p, "comments", "calls");
                });
    }

    private void chooseDate(LocalDate d, java.util.function.Consumer<LocalDate> cb) {
        new DatePickerDialog(
                        screen.host,
                        (p, y, m, day) -> cb.accept(LocalDate.of(y, m + 1, day)),
                        d.getYear(),
                        d.getMonthValue() - 1,
                        d.getDayOfMonth())
                .show();
    }

    private void member(JSONObject m, String range) {
        screen.show(first(m, "name", "email"));
        String id = s(m, "id");
        screen.detail(s(m, "role"));
        screen.row(
                "Assigned leads",
                s(m, "assigned"),
                () -> leadList("Assigned leads", query("/leads?limit=25", "assignedToUid", id)));
        for (String k :
                List.of(
                        "comments",
                        "calls",
                        "connected",
                        "leadsWorked",
                        "pending",
                        "overdue",
                        "completed",
                        "stageChanges")) if (m.has(k)) screen.row(human(k), s(m, k), null);
        groups(objs(m, "stages"), "");
        screen.section("Activity");
        screen.list(
                "/team/members/" + id + "/activities?" + range,
                "No recent activity.",
                a -> {
                    JSONObject l = obj(a, "lead");
                    screen.row(
                            first(a, "notes", "title", "type"),
                            join(s(l, "name"), date(a, "createdAt")),
                            l.length() == 0 ? null : () -> screen.host.jump("lead", s(l, "id")));
                });
    }
}
