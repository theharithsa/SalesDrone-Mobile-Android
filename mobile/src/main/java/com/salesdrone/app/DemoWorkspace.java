package com.salesdrone.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import com.salesdrone.app.data.ApiError;
import com.salesdrone.app.data.LeadCreateInput;
import com.salesdrone.app.data.LeadIcons;
import com.salesdrone.app.data.Result;
import com.salesdrone.app.data.WorkspaceApi;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Scanner;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** A device-local workspace with the live API's response shapes. Never contacts the CRM. */
final class DemoWorkspace implements WorkspaceApi {
    private static final String UID = "demo-rep";
    private static final ExecutorService DISK = Executors.newSingleThreadExecutor();
    private final Context app;
    private final SharedPreferences preferences;
    private final Handler main = new Handler(Looper.getMainLooper());

    DemoWorkspace(Context context) {
        this(context, context.getSharedPreferences("native-demo-v1", Context.MODE_PRIVATE));
    }
    DemoWorkspace(Context context, SharedPreferences preferences) {
        app = context.getApplicationContext();
        this.preferences = preferences;
    }

    private interface Request {
        JSONObject apply(JSONObject db) throws Exception;
    }

    private static JSONObject object(Object... fields) {
        JSONObject out = new JSONObject();
        try {
            for (int i = 0; i < fields.length; i += 2) out.put((String) fields[i], fields[i + 1]);
        } catch (org.json.JSONException e) {
            throw new IllegalArgumentException(e);
        }
        return out;
    }

    JSONObject profile() {
        JSONObject identity =
                object("uid", UID, "id", UID, "name", "Jordan Diaz", "email", "rep@example.invalid");
        JSONObject member = object("id", UID, "uid", UID, "name", "Jordan Diaz", "role", "SDR", "scope",
                "all", "active", true, "version", 1, "capabilities",
                new JSONArray(Arrays.asList(
                        "leads:read", "leads:create", "leads:edit", "activities:write", "tasks:write")));
        return object("identity", identity, "member", member, "mode", "demo", "preferences", personalPreferences(),
                "invitation", JSONObject.NULL, "workspaceSettings", object());
    }

    private JSONObject personalPreferences() {
        try {
            return new JSONObject(preferences.getString("personal-settings", "{}"));
        } catch (org.json.JSONException e) {
            return object();
        }
    }

    @Override public void emailThreads(String folder, String cursor, Result<JSONObject> result) {
        result.failure(new ApiError(403, "DEMO", "Open the review workspace to try email."));
    }

    @Override public void readSettings(SettingsResource resource, Result<JSONObject> result) {
        if (resource == SettingsResource.PREFERENCES) result.success(personalPreferences());
        else result.failure(new ApiError(403, "DEMO", "This setting requires a live workspace."));
    }

    @Override public void updateSettings(SettingsResource resource, JSONObject body, Result<JSONObject> result) {
        if (resource != SettingsResource.PREFERENCES) {
            result.failure(new ApiError(403, "DEMO", "This setting requires a live workspace."));
            return;
        }
        run(result, ignored -> {
            JSONObject saved = personalPreferences();
            for (java.util.Iterator<String> keys = body.keys(); keys.hasNext();) {
                String key = keys.next();
                saved.put(key, body.get(key));
            }
            if (!preferences.edit().putString("personal-settings", saved.toString()).commit())
                throw new ApiError(0, "STORAGE", "The device could not save your preferences.");
            return saved;
        });
    }

    private JSONObject load() throws Exception {
        String persisted = preferences.getString("records", null);
        if (persisted != null)
            return new JSONObject(persisted);
        JSONObject db;
        try (InputStream input = app.getAssets().open("demo.json");
                Scanner scanner = new Scanner(input, "UTF-8").useDelimiter("\\A")) {
            db = new JSONObject(scanner.next());
        }
        String created = Instant.now().minusSeconds(86400).toString();
        for (String collection : new String[] {"leads", "activities", "tasks"}) {
            JSONArray rows = db.getJSONArray(collection);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                row.put("createdAt", created);
                if ("tasks".equals(collection)) {
                    int[] hours = {10, 13, 15};
                    row.put("dueAt",
                            LocalDate.now()
                                    .atTime(hours[i], i == 0 ? 30 : 0)
                                    .atZone(ZoneId.systemDefault())
                                    .toInstant()
                                    .toString());
                    initializeTask(db, row);
                }
            }
        }
        db.put("writes", new JSONObject());
        store(db);
        return db;
    }

    private void store(JSONObject db) throws ApiError {
        if (!preferences.edit().putString("records", db.toString()).commit())
            throw new ApiError(0, "STORAGE", "The device could not save this change.");
    }

    private void run(Result<JSONObject> result, Request request) {
        DISK.execute(() -> {
            try {
                JSONObject response = request.apply(load());
                main.post(() -> result.success(response));
            } catch (ApiError error) {
                main.post(() -> result.failure(error));
            } catch (Exception e) {
                main.post(()
                                  -> result.failure(new ApiError(0, "LOCAL_DATA",
                                          "The sample workspace could not complete this request.")));
            }
        });
    }

    void reportSample(Result<JSONObject> result) {
        run(result, db -> object("leads", db.getJSONArray("leads"), "tasks", db.getJSONArray("tasks"),
                "activities", db.getJSONArray("activities")));
    }

    @Override public void dashboard(Result<JSONObject> result) {
        run(result, db -> {
            ZoneId zone = ZoneId.systemDefault();
            try {
                zone = ZoneId.of(personalPreferences().optString("timezone", zone.getId()));
            } catch (java.time.DateTimeException ignored) { }
            return DemoTools.dashboard(db, UID, Instant.now(), zone);
        });
    }

    @Override public void dashboardInsights(Result<JSONObject> result) {
        result.failure(new ApiError(403, "DEMO", "The demo uses sample figures only."));
    }

    private void write(
            String route, JSONObject body, String key, Result<JSONObject> result, Request change) {
        run(result, db -> {
            if (key == null || key.isEmpty())
                throw new ApiError(400, "INVALID_KEY", "A save requires an attempt key.");
            JSONObject writes = db.getJSONObject("writes");
            String fingerprint = route + "\n" + body.toString();
            JSONObject prior = writes.optJSONObject(key);
            if (prior != null) {
                if (!fingerprint.equals(prior.getString("input")))
                    throw new ApiError(
                            409, "IDEMPOTENCY_CONFLICT", "This save has changed. Open the record again.");
                return prior.getJSONObject("response");
            }
            JSONObject response = change.apply(db);
            writes.put(key, object("input", fingerprint, "response", new JSONObject(response.toString())));
            store(db);
            return response;
        });
    }

    // Older persisted demo workspaces acquire their sample inbox on first access.
    private JSONArray inbox(JSONObject db) throws Exception {
        JSONArray rows = db.optJSONArray("notifications");
        if (rows != null) return rows;
        String created = Instant.now().toString();
        rows = new JSONArray()
                .put(object("id", "assigned-anika", "kind", "lead_assigned", "leadId", "anika",
                        "title", "A lead was assigned to you", "body", "Review Anika Rao’s enquiry.",
                        "createdAt", created, "readAt", JSONObject.NULL))
                .put(object("id", "due-callback", "kind", "task_due", "taskId", "callback",
                        "title", "Callback reminder", "body", "Your scheduled callback is due.",
                        "createdAt", created, "readAt", JSONObject.NULL));
        db.put("notifications", rows);
        store(db);
        return rows;
    }

    @Override public void notifications(String cursor, Result<JSONObject> result) {
        run(result, db -> {
            JSONArray rows = inbox(db);
            List<JSONObject> list = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) list.add(rows.getJSONObject(i));
            return page(list, cursor);
        });
    }

    @Override public void setNotificationRead(String id, boolean read, Result<JSONObject> result) {
        run(result, db -> {
            inbox(db);
            find(db, "notifications", id).put("readAt", read ? Instant.now().toString() : JSONObject.NULL);
            store(db);
            return object("ok", true);
        });
    }

    @Override public void task(String id, Result<JSONObject> result) {
        run(result, db -> find(db, "tasks", id));
    }

    private static JSONObject find(JSONObject db, String collection, String id) throws Exception {
        JSONArray rows = db.getJSONArray(collection);
        for (int i = 0; i < rows.length(); i++)
            if (id.equals(rows.getJSONObject(i).optString("id")))
                return rows.getJSONObject(i);
        throw new ApiError(404, "NOT_FOUND", "This record is no longer available.");
    }
    private static void checkVersion(JSONObject row, JSONObject body) throws ApiError {
        if (row.optInt("version") != body.optInt("expectedVersion", -1))
            throw new ApiError(409, "STALE_VERSION", "This record changed. Refresh it before saving.");
    }
    private static void update(JSONObject target, JSONObject body, String... allowed) throws Exception {
        for (String field : allowed)
            if (body.has(field))
                target.put(field, body.get(field));
    }
    private static void bump(JSONObject row) throws Exception {
        row.put("version", row.optInt("version") + 1).put("updatedAt", Instant.now().toString());
    }
    private static JSONObject page(List<JSONObject> rows, String cursor) throws ApiError {
        int start = 0;
        try {
            if (cursor != null && !cursor.isEmpty())
                start = Integer.parseInt(cursor);
        } catch (NumberFormatException e) {
            throw new ApiError(400, "INVALID_CURSOR", "Refresh the list.");
        }
        if (start < 0 || start > rows.size())
            throw new ApiError(400, "INVALID_CURSOR", "Refresh the list.");
        int end = Math.min(start + 25, rows.size());
        return object("items", new JSONArray(rows.subList(start, end)), "nextCursor",
                end < rows.size() ? Integer.toString(end) : JSONObject.NULL);
    }
    @Override public void companies(String search, String cursor, Result<JSONObject> result) {
        run(result, db -> {
            String prefix = search.trim().toLowerCase(Locale.ROOT);
            java.util.TreeMap<String, JSONObject> names = new java.util.TreeMap<>();
            JSONArray leads = db.getJSONArray("leads");
            for (int i = 0; i < leads.length(); i++) {
                JSONObject lead = leads.getJSONObject(i);
                String name = lead.optString("company").trim();
                String key = name.toLowerCase(Locale.ROOT);
                if (!lead.optBoolean("archived") && !key.isEmpty() && key.startsWith(prefix))
                    names.putIfAbsent(key, object("key", key, "name", name));
            }
            return page(new ArrayList<>(names.values()), cursor);
        });
    }

    @Override public void companyLeads(String name, String cursor, Result<JSONObject> result) {
        run(result, db -> {
            List<JSONObject> matches = new ArrayList<>();
            JSONArray leads = db.getJSONArray("leads");
            for (int i = 0; i < leads.length(); i++) {
                JSONObject lead = leads.getJSONObject(i);
                if (!lead.optBoolean("archived") && name.trim().equalsIgnoreCase(lead.optString("company").trim()))
                    matches.add(lead);
            }
            matches.sort(Comparator.comparing(lead -> lead.optString("name")));
            return page(matches, cursor);
        });
    }

    public void leads(String field, String search, String cursor, Result<JSONObject> result) {
        leadsByStage(field, search, "", cursor, result);
    }

    @Override public void leadsByStage(String field, String search, String stage, String cursor, Result<JSONObject> result) {
        run(result, db -> {
            List<JSONObject> matches = new ArrayList<>();
            String needle = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
            JSONArray rows = db.getJSONArray("leads");
            for (int i = 0; i < rows.length(); i++) {
                JSONObject lead = rows.getJSONObject(i);
                if (!lead.optBoolean("archived") && (stage.isEmpty() || stage.equals(lead.optString("stage")))
                        && matchesSearch(db, lead, field, needle))
                    matches.add(lead);
            }
            matches.sort(Comparator.comparing(row -> row.optString("name")));
            return page(matches, cursor);
        });
    }
    private static boolean matchesSearch(JSONObject db, JSONObject lead, String field, String needle) throws Exception {
        if (needle.isEmpty()) return true;
        if (field == null || field.isEmpty()) field = "name";
        if ("all".equals(field)) {
            for (String key : Arrays.asList("name", "company", "phone", "email", "source", "zone", "location", "comments", "latestComment", "initialDiscussion"))
                if (lead.optString(key).toLowerCase(Locale.ROOT).contains(needle)) return true;
            JSONObject custom = lead.optJSONObject("customFields");
            if (custom != null) for (java.util.Iterator<String> keys = custom.keys(); keys.hasNext();)
                if (custom.optString(keys.next()).toLowerCase(Locale.ROOT).contains(needle)) return true;
            JSONArray notes = db.getJSONArray("activities");
            for (int i = 0; i < notes.length(); i++) {
                JSONObject note = notes.getJSONObject(i);
                if (lead.optString("id").equals(note.optString("leadId")) && "note".equals(note.optString("type"))
                        && note.optString("notes").toLowerCase(Locale.ROOT).contains(needle)) return true;
            }
            return false;
        }
        String value = lead.optString(field).toLowerCase(Locale.ROOT);
        return switch (field) {
            case "phone", "email" -> value.equals(needle);
            case "name", "company" -> value.startsWith(needle);
            default -> value.contains(needle);
        };
    }

    public void lead(String id, Result<JSONObject> result) {
        run(result, db -> {
            JSONObject lead = find(db, "leads", id);
            if (!lead.has("avatarId")) lead.put("avatarId", JSONObject.NULL);
            return lead;
        });
    }

    public void activities(String id, String cursor, Result<JSONObject> result) {
        leadCollection(id, LeadCollection.ACTIVITY, cursor, result);
    }

    @Override public void leadScore(String id, Result<JSONObject> result) {
        run(result, db -> {
            find(db, "leads", id);
            JSONObject scores = db.optJSONObject("scores");
            JSONObject score = scores == null ? null : scores.optJSONObject(id);
            return score == null ? object("status", "Ready", "score", JSONObject.NULL, "factors", new JSONArray()) : score;
        });
    }

    @Override public void leadCollection(String id, LeadCollection collection, String cursor, Result<JSONObject> result) {
        run(result, db -> {
            find(db, "leads", id);
            List<JSONObject> list = new ArrayList<>();
            JSONArray rows = db.optJSONArray(collection.path);
            if (rows != null) for (int i = rows.length() - 1; i >= 0; i--) {
                JSONObject row = rows.getJSONObject(i);
                if (!id.equals(row.optString("leadId"))) continue;
                if (collection == LeadCollection.TASKS) {
                    if (row.optBoolean("deleted")) continue;
                    row.put("responsible", object("id", UID, "name", "Jordan Diaz"));
                    row.put("sharedLeadContext", id);
                }
                list.add(row);
            }
            if (collection == LeadCollection.TASKS) list.sort(Comparator.comparing(row -> row.optString("dueAt")));
            JSONObject page = page(list, cursor);
            if (collection == LeadCollection.JOURNEY) {
                boolean fromCreation = list.stream().anyMatch(row -> row.optInt("leadVersion") == 1);
                page.put("historyComplete", fromCreation);
            }
            return page;
        });
    }
    public void fieldOptions(Result<JSONObject> result) {
        run(result,
                db
                -> object("version", 1, "customFields", new JSONArray(Arrays.asList(
                        object("id", "cf_rollout", "label", "Rollout scope", "type", "text"),
                        object("id", "cf_channels", "label", "Preferred channels", "type", "multiSelect",
                                "options", new JSONArray(Arrays.asList("Email", "Phone", "Meeting"))))),
                        "values",
                        object("stage",
                                new JSONArray(Arrays.asList("New", "Working", "Qualified", "Meeting booked",
                                        "Nurture", "Disqualified", "Won")),
                                "outcome",
                                new JSONArray(Arrays.asList("Connected", "No answer", "Busy", "Voicemail",
                                        "Wrong number", "Failed")),
                                "source", new JSONArray(Arrays.asList("Referral", "Website", "Other")),
                                "countryCode", new JSONArray(Arrays.asList("+91", "+1", "+44")))));
    }
    public void tasks(String cursor, Result<JSONObject> result) {
        run(result, db -> {
            List<JSONObject> all = new ArrayList<>();
            JSONArray rows = db.getJSONArray("tasks");
            for (int i = 0; i < rows.length(); i++) {
                JSONObject task = rows.getJSONObject(i);
                if (!task.isNull("leadId"))
                    task.put("lead", find(db, "leads", task.getString("leadId")));
                all.add(task);
            }
            all.sort(Comparator.comparing(row -> row.optString("dueAt")));
            return page(all, cursor);
        });
    }
    public void createLead(JSONObject body, String key, Result<JSONObject> result) {
        write("leads", body, key, result, db -> {
            LeadCreateInput.validate(body);
            JSONObject row = object("id", UUID.randomUUID().toString(), "stage", "New", "assignedToUid",
                    UID, "createdAt", Instant.now().toString());
            copyLeadFields(row, body);
            bump(row);
            db.getJSONArray("leads").put(row);
            recordStage(db, row, "");
            recordDiscussion(db, row, "");
            return row;
        });
    }
    private static void copyLeadFields(JSONObject row, JSONObject body) throws Exception {
        update(row, body, "name", "company", "phone", "countryCode", "email", "source", "stage", "jobTitle",
                "location", "zone", "legacyStatus", "website", "comments", "initialDiscussion", "enquiryDate");
        JSONObject patch = body.optJSONObject("customFields");
        if (patch != null) {
            JSONObject values = row.optJSONObject("customFields");
            if (values == null) values = new JSONObject();
            for (java.util.Iterator<String> it = patch.keys(); it.hasNext();) {
                String key = it.next();
                values.put(key, patch.get(key));
            }
            row.put("customFields", values);
        }
    }

    private static void recordDiscussion(JSONObject db, JSONObject lead, String prior) throws Exception {
        String notes = lead.optString("initialDiscussion").trim();
        if (notes.isEmpty() || notes.equals(prior)) return;
        db.getJSONArray("activities").put(object("id", UUID.randomUUID().toString(), "leadId", lead.getString("id"),
                "type", "note", "notes", notes, "actorUid", UID, "revision", 1, "createdAt", lead.getString("updatedAt")));
        lead.put("latestComment", notes);
    }

    private static void recordStage(JSONObject db, JSONObject row, String from) throws Exception {
        String to = row.optString("stage");
        if (from.equals(to)) return;
        JSONArray changes = db.optJSONArray("journey");
        if (changes == null) db.put("journey", changes = new JSONArray());
        changes.put(object("id", UUID.randomUUID().toString(), "leadId", row.getString("id"),
                "from", from, "to", to, "leadVersion", row.optInt("version"), "createdAt", row.getString("updatedAt")));
    }
    public void updateLead(String id, JSONObject body, String key, Result<JSONObject> result) {
        write("leads/" + id, body, key, result, db -> {
            JSONObject lead = find(db, "leads", id);
            checkVersion(lead, body);
            String oldStage = lead.optString("stage"), oldDiscussion = lead.optString("initialDiscussion");
            if (body.has("avatarId")) {
                if (!body.isNull("avatarId") && LeadIcons.indexOf(body.optString("avatarId")) < 0)
                    throw new ApiError(400, "AVATAR", "Choose an available lead icon.");
                lead.put("avatarId", body.get("avatarId"));
            }
            copyLeadFields(lead, body);
            bump(lead);
            recordStage(db, lead, oldStage);
            recordDiscussion(db, lead, oldDiscussion);
            return lead;
        });
    }
    public void addActivity(String id, JSONObject body, String key, Result<JSONObject> result) {
        write("activities/" + id, body, key, result, db -> {
            JSONObject lead = find(db, "leads", id);
            checkVersion(lead, body);
            boolean call = "call".equals(body.optString("type"));
            if (lead.optBoolean("archived")
                    || (call && (lead.optBoolean("doNotContact") || lead.optBoolean("needsReview"))))
                throw new ApiError(409, "OUTREACH_RESTRICTED", "Outreach is restricted on this lead.");
            if (call ? body.optString("outcome").isEmpty() : body.optString("notes").trim().isEmpty())
                throw new ApiError(400, "INCOMPLETE_ACTIVITY", "Add a comment or choose a call outcome.");
            String now = Instant.now().toString();
            JSONObject activity = object("id", UUID.randomUUID().toString(), "leadId", id, "actorUid", UID,
                    "createdAt", now, "revision", 1);
            update(activity, body, "type", "outcome", "disposition", "durationSeconds", "notes");
            db.getJSONArray("activities").put(activity);
            if (call)
                lead.put("lastContactAt", now).put("lastCallOutcome", body.optString("outcome"));
            if (!body.optString("notes").isEmpty())
                lead.put("latestComment", body.optString("notes"));
            bump(lead);
            return object("lead", lead, "activity", activity);
        });
    }
    private static void initializeTask(JSONObject db, JSONObject row) throws Exception {
        row.put("state", "Pending")
                .put("changeHistory", new JSONArray())
                .put("version", 1)
                .put("canManage", true)
                .put("canEditOwn", true)
                .put("recipientUid", UID)
                .put("creatorUid", UID)
                .put("responsible", object("id", UID, "name", "Jordan Diaz"));
        if (!row.isNull("leadId"))
            row.put("lead", find(db, "leads", row.getString("leadId")));
    }
    public void createTask(JSONObject body, String key, Result<JSONObject> result) {
        write("tasks", body, key, result, db -> {
            if (body.optString("title").trim().isEmpty() || body.optString("dueAt").isEmpty())
                throw new ApiError(400, "TASK_INCOMPLETE", "Enter a title and due date.");
            JSONObject row =
                    object("id", UUID.randomUUID().toString(), "createdAt", Instant.now().toString());
            update(row, body, "title", "kind", "leadId", "dueAt", "timezone");
            initializeTask(db, row);
            db.getJSONArray("tasks").put(row);
            return row;
        });
    }
    private static JSONObject editTask(JSONObject db, String id, JSONObject body) throws Exception {
        JSONObject row = find(db, "tasks", id);
        checkVersion(row, body);
        String previous = row.optString("state");
        update(row, body, "title", "dueAt", "kind", "timezone", "state");
        String current = row.optString("state");
        String action = previous.equals(current) ? "Rescheduled"
                : current.equals("Completed")    ? "Completed"
                                                 : "Reopened";
        String now = Instant.now().toString();
        if ("Completed".equals(action))
            row.put("completedAt", now);
        else if ("Reopened".equals(action))
            row.remove("completedAt");
        JSONArray history = row.optJSONArray("changeHistory");
        if (history == null) {
            history = new JSONArray();
            row.put("changeHistory", history);
        }
        if (history.length() == 100)
            history.remove(0);
        history.put(object(
                "action", action, "comment", body.optString("comment"), "actorUid", UID, "createdAt", now));
        bump(row);
        return row;
    }
    public void deleteTask(String id, JSONObject body, String key, Result<JSONObject> result) {
        write("tasks/delete/" + id, body, key, result, db -> {
            JSONObject row = find(db, "tasks", id);
            checkVersion(row, body);
            if (!UID.equals(row.optString("recipientUid"))) throw new ApiError(403, "FORBIDDEN", "This task belongs to another member.");
            row.put("deleted", true).put("state", "Cancelled");
            bump(row);
            return object("ok", true);
        });
    }

    public void updateTask(String id, JSONObject body, String key, Result<JSONObject> result) {
        write("tasks/" + id, body, key, result, db -> editTask(db, id, body));
    }
    public void updateSharedTask(
            String leadId, String id, JSONObject body, String key, Result<JSONObject> result) {
        write("leads/" + leadId + "/tasks/" + id, body, key, result, db -> {
            if (!leadId.equals(find(db, "tasks", id).optString("leadId")))
                throw new ApiError(403, "FORBIDDEN", "Task is outside this lead.");
            return editTask(db, id, body);
        });
    }
}
