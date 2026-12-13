package com.salesdrone.app;

import android.net.Uri;

import com.salesdrone.app.data.*;

import org.json.*;

import java.time.*;
import java.util.*;

/** In-device reports only use the sample workspace's existing records. */
final class DemoTools {
    private static JSONObject json(Object... fields) throws JSONException {
        var o = new JSONObject();
        for (int i = 0; i < fields.length; i += 2) o.put((String) fields[i], fields[i + 1]);
        return o;
    }

    private static List<JSONObject> rows(JSONObject source, String key) {
        List<JSONObject> r = new ArrayList<>();
        var a = source.optJSONArray(key);
        if (a != null)
            for (int i = 0; i < a.length(); i++)
                if (a.optJSONObject(i) != null) r.add(a.optJSONObject(i));
        return r;
    }

    private static String param(Uri u, String k) {
        return Objects.toString(u.getQueryParameter(k), "");
    }

    private static String val(JSONObject lead, String key) {
        JSONObject o = key.startsWith("cf_") ? lead.optJSONObject("customFields") : lead;
        return o == null || o.isNull(key) ? "" : o.optString(key);
    }

    static JSONObject dashboard(JSONObject db, String uid, Instant now, ZoneId zone) throws JSONException {
        LocalDate today = now.atZone(zone).toLocalDate();
        Map<LocalDate, JSONObject> days = new LinkedHashMap<>();
        for (int i = 13; i >= 0; i--) {
            LocalDate date = today.minusDays(i);
            days.put(date, json("date", date.toString(), "calls", 0, "connected", 0, "newLeads", 0));
        }
        Set<String> active = new HashSet<>();
        Map<String, Integer> stages = new LinkedHashMap<>();
        JSONObject scores = db.optJSONObject("scores");
        List<JSONObject> priority = new ArrayList<>();
        int scored = 0, high = 0;
        for (JSONObject lead : rows(db, "leads")) {
            if (lead.optBoolean("archived")) continue;
            String id = lead.optString("id");
            active.add(id);
            stages.merge(lead.optString("stage", "Not recorded"), 1, Integer::sum);
            JSONObject day = activityDay(days, lead, zone);
            if (day != null) day.put("newLeads", day.optInt("newLeads") + 1);
            JSONObject score = scores == null ? null : scores.optJSONObject(id);
            if (score == null || !"Ready".equals(score.optString("status")) || score.isNull("score")) continue;
            scored++;
            int value = score.optInt("score");
            if (value >= 70) high++;
            if (!lead.optBoolean("needsReview") && !lead.optBoolean("doNotContact"))
                priority.add(json("leadId", id, "name", lead.optString("name"), "score", value));
        }
        priority.sort(Comparator.comparingInt((JSONObject p) -> p.optInt("score")).reversed());
        int calls = 0, connected = 0;
        for (JSONObject call : rows(db, "activities")) {
            if (!"call".equals(call.optString("type")) || !uid.equals(call.optString("actorUid"))
                    || !active.contains(call.optString("leadId"))) continue;
            JSONObject day = activityDay(days, call, zone);
            if (day == null) continue;
            day.put("calls", day.optInt("calls") + 1);
            calls++;
            if ("Connected".equals(call.optString("outcome"))) {
                day.put("connected", day.optInt("connected") + 1);
                connected++;
            }
        }
        List<JSONObject> tasks = rows(db, "tasks");
        tasks.removeIf(t -> !"Pending".equals(t.optString("state")) || t.optBoolean("deleted")
                || !uid.equals(t.optString("recipientUid"))
                || (!t.isNull("leadId") && !t.optString("leadId").isEmpty() && !active.contains(t.optString("leadId"))));
        tasks.sort(Comparator.comparing(t -> t.optString("dueAt")));
        int overdue = 0, dueToday = 0;
        for (JSONObject task : tasks) {
            Instant due = Instant.parse(task.getString("dueAt"));
            if (due.isBefore(now)) overdue++;
            else if (due.atZone(zone).toLocalDate().equals(today)) dueToday++;
        }
        JSONObject facts = json("pendingTasks", tasks.size(), "overdueTasks", overdue, "dueToday", dueToday,
                "calls14", calls, "connected14", connected, "knownScores", scored, "highPriorityLeads", high,
                "unscoredLeads", active.size() - scored);
        JSONArray groups = stageGroups(stages);
        return json("asOf", now.toString(), "timezone", zone.getId(), "intelligenceEnabled", true,
                "coverage", json("totalLeads", active.size(), "leadsScanned", active.size()), "facts", facts,
                "trend", new JSONArray(days.values()), "tasks", new JSONArray(tasks), "stages", groups,
                "priority", new JSONArray(priority.subList(0, Math.min(priority.size(), 6))),
                "visualization", json("field", "stage", "label", "Sales stage", "groups", groups));
    }

    private static JSONObject activityDay(Map<LocalDate, JSONObject> days, JSONObject row, ZoneId zone) {
        try {
            return days.get(Instant.parse(row.optString("createdAt")).atZone(zone).toLocalDate());
        } catch (DateTimeException missingDate) {
            return null;
        }
    }

    private static JSONArray stageGroups(Map<String, Integer> counts) throws JSONException {
        JSONArray stages = new JSONArray();
        for (var entry : counts.entrySet())
            stages.put(json("label", entry.getKey(), "value", entry.getValue(), "filterable", true));
        return stages;
    }

    static void request(
            WorkspaceToolActivity h,
            DemoWorkspace store,
            String method,
            String path,
            JSONObject body,
            Result<JSONObject> cb) {
        try {
            Uri uri = Uri.parse(path);
            String p = uri.getPath(), cursor = param(uri, "cursor");
            if (p.equals("/dashboard")) {
                store.dashboard(cb);
                return;
            }
            String lead = h.leadId;
            if (p.equals("/leads/" + lead) && method.equals("GET")) {
                store.lead(lead, cb);
                return;
            }
            if (p.equals("/leads/" + lead + "/score")) {
                store.leadScore(lead, cb);
                return;
            }
            for (var collection : WorkspaceApi.LeadCollection.values())
                if (p.equals("/leads/" + lead + "/" + collection.path) && method.equals("GET")) {
                    store.leadCollection(lead, collection, cursor, cb);
                    return;
                }
            var source = h.sampleData;
            var leads = rows(source, "leads");
            leads.removeIf(l -> l.optBoolean("archived"));
            var acts = rows(source, "activities");
            var tasks = rows(source, "tasks");
            if (p.equals("/leads") || p.equals("/leads/export")) {
                Uri criteria = uri;
                if (body != null) {
                    var b = uri.buildUpon();
                    for (var it = body.keys(); it.hasNext(); ) {
                        String k = it.next();
                        b.appendQueryParameter(k, body.optString(k));
                    }
                    criteria = b.build();
                }
                String search = param(criteria, "search").toLowerCase(Locale.ROOT),
                        field = param(criteria, "field");
                String filters = param(criteria, "filters");
                for (var it = leads.iterator(); it.hasNext(); ) {
                    var row = it.next();
                    boolean matches = true;
                    for (String key : new String[] {"source", "stage", "assignedToUid"}) {
                        String v = param(criteria, key);
                        if (!v.isEmpty()
                                && !val(row, key).equals(v.equals("__unassigned__") ? "" : v))
                            matches = false;
                    }
                    if (!search.isEmpty()) {
                        String v =
                                field.isEmpty() || field.equals("all")
                                        ? row.toString()
                                        : val(row, field);
                        if (field.equals("all"))
                            for (var a : acts)
                                if (row.optString("id").equals(a.optString("leadId")))
                                    v += " " + a.optString("notes");
                        if (!v.toLowerCase(Locale.ROOT).contains(search)) matches = false;
                    }
                    if (!filters.isEmpty()) {
                        var f = new JSONArray(filters);
                        for (int i = 0; i < f.length(); i++) {
                            var filter = f.getJSONObject(i);
                            String v = val(row, filter.optString("field"));
                            String target = filter.optString("value").toLowerCase(Locale.ROOT);
                            String actual = v.toLowerCase(Locale.ROOT);
                            boolean matched =
                                    switch (filter.optString("op")) {
                                        case "empty" -> actual.isEmpty();
                                        case "notEmpty" -> !actual.isEmpty();
                                        case "before" ->
                                                !actual.isEmpty() && actual.compareTo(target) < 0;
                                        case "after" -> actual.compareTo(target) > 0;
                                        case "startsWith" -> actual.startsWith(target);
                                        case "contains" -> actual.contains(target);
                                        default -> actual.equals(target);
                                    };
                            if (!matched) matches = false;
                        }
                    }
                    if (!matches) it.remove();
                }
                if (p.endsWith("/export")) {
                    JSONArray cols = body.getJSONArray("columns"),
                            records = new JSONArray(),
                            comments = new JSONArray();
                    for (var row : leads) {
                        var values = new JSONArray();
                        for (int i = 0; i < cols.length(); i++)
                            values.put(val(row, cols.getString(i)));
                        records.put(
                                json(
                                        "id",
                                        row.optString("id"),
                                        "version",
                                        row.optInt("version"),
                                        "values",
                                        values));
                        if (body.optBoolean("includeComments"))
                            for (var a : acts)
                                if (row.optString("id").equals(a.optString("leadId"))
                                        && "note".equals(a.optString("type")))
                                    comments.put(
                                            json(
                                                    "leadName",
                                                    row.optString("name"),
                                                    "createdAt",
                                                    a.optString("createdAt"),
                                                    "text",
                                                    a.optString("notes")));
                    }
                    cb.success(json("policyVersion", 1, "rows", records, "comments", comments));
                } else cb.success(page(leads, uri));
                return;
            }
            if (p.equals("/lead-assignees")) {
                cb.success(
                        json(
                                "items",
                                new JSONArray()
                                        .put(
                                                json(
                                                        "id",
                                                        "demo-rep",
                                                        "uid",
                                                        "demo-rep",
                                                        "name",
                                                        "Jordan Diaz"))));
                return;
            }
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (var row : leads)
                counts.merge(row.optString("stage", "Not recorded"), 1, Integer::sum);
            JSONArray stages = stageGroups(counts);
            int pending =
                    (int)
                            tasks.stream()
                                    .filter(t -> "Pending".equals(t.optString("state")))
                                    .count();
            if (p.startsWith("/team")) {
                Instant until =
                        param(uri, "to").isEmpty()
                                ? Instant.now()
                                : Instant.parse(param(uri, "to"));
                Instant start =
                        param(uri, "from").isEmpty()
                                ? until.minus(
                                        Duration.ofDays(
                                                param(uri, "days").isEmpty()
                                                        ? 30
                                                        : Integer.parseInt(param(uri, "days"))))
                                : Instant.parse(param(uri, "from"));
                acts.removeIf(
                        a -> {
                            try {
                                Instant t = Instant.parse(a.optString("createdAt"));
                                return t.isBefore(start) || t.isAfter(until);
                            } catch (Exception e) {
                                return true;
                            }
                        });
                if (!p.equals("/team")) {
                    for (var a : acts)
                        for (var l : leads)
                            if (l.optString("id").equals(a.optString("leadId"))) a.put("lead", l);
                    cb.success(page(acts, uri));
                    return;
                }
                long notes = acts.stream().filter(a -> a.optString("type").equals("note")).count(),
                        calls =
                                acts.stream()
                                        .filter(a -> a.optString("type").equals("call"))
                                        .count();
                cb.success(
                        json(
                                "members",
                                new JSONArray()
                                        .put(
                                                json(
                                                        "id",
                                                        "demo-rep",
                                                        "name",
                                                        "Jordan Diaz",
                                                        "role",
                                                        "SDR",
                                                        "assigned",
                                                        leads.stream()
                                                                .filter(
                                                                        l ->
                                                                                "demo-rep"
                                                                                        .equals(
                                                                                                l
                                                                                                        .optString(
                                                                                                                "assignedToUid")))
                                                                .count(),
                                                        "comments",
                                                        notes,
                                                        "calls",
                                                        calls,
                                                        "pending",
                                                        pending,
                                                        "completed",
                                                        tasks.stream()
                                                                .filter(
                                                                        t ->
                                                                                "Completed"
                                                                                        .equals(
                                                                                                t
                                                                                                        .optString(
                                                                                                                "state")))
                                                                .count(),
                                                        "stages",
                                                        stages))));
                return;
            }
            if (p.equals("/lead-scores")
                    || p.equals("/lead-hygiene/scans")
                    || p.equals("/lead-assistant/conversations")) {
                cb.success(json("items", new JSONArray()));
                return;
            }
            cb.failure(new ApiError(400, "DEMO", "This action requires a signed-in workspace."));
        } catch (Exception e) {
            cb.failure(new ApiError(400, "DEMO", "The sample record could not be loaded."));
        }
    }

    private static JSONObject page(List<JSONObject> list, Uri uri) throws JSONException {
        int offset = param(uri, "cursor").isEmpty() ? 0 : Integer.parseInt(param(uri, "cursor"));
        int limit = param(uri, "limit").isEmpty() ? 25 : Integer.parseInt(param(uri, "limit"));
        int end = Math.min(list.size(), offset + limit);
        return json(
                "items",
                new JSONArray(list.subList(Math.min(offset, list.size()), end)),
                "nextCursor",
                end < list.size() ? Integer.toString(end) : JSONObject.NULL);
    }
}
