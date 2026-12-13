package com.salesdrone.app;

import static org.junit.Assert.*;

import android.content.Context;
import com.salesdrone.app.data.WorkspaceApi.LeadCollection;
import org.json.JSONArray;
import android.content.SharedPreferences;
import androidx.test.platform.app.InstrumentationRegistry;
import com.salesdrone.app.data.ApiError;
import com.salesdrone.app.data.Result;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import com.salesdrone.app.data.WorkspaceApi.SettingsResource;
import org.junit.Test;

public class WorkspaceTest {
    private interface Operation {
        void run(Result<JSONObject> result);
    }
    private static JSONObject request(Operation op) throws Exception {
        CountDownLatch completed = new CountDownLatch(1);
        JSONObject[] response = {null};
        ApiError[] failure = {null};
        op.run(new Result<JSONObject>() {
            public void success(JSONObject value) {
                response[0] = value;
                completed.countDown();
            }
            public void failure(ApiError error) {
                failure[0] = error;
                completed.countDown();
            }
        });
        assertTrue("Workspace request timed out", completed.await(10, TimeUnit.SECONDS));
        if (failure[0] != null)
            throw failure[0];
        return response[0];
    }

    @Test public void leadIconIsPartOfTheVersionedRecordAndResetIsExplicit() throws Exception {
        Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file = "qa-icons-" + UUID.randomUUID();
        try {
            DemoWorkspace ws = new DemoWorkspace(c, c.getSharedPreferences(file, Context.MODE_PRIVATE));
            JSONObject before = request(r -> ws.lead("anika", r));
            assertTrue(before.has("avatarId") && before.isNull("avatarId"));
            int version = before.getInt("version");
            JSONObject set = new JSONObject().put("avatarId", "sd-04").put("expectedVersion", version);
            String key = UUID.randomUUID().toString();
            JSONObject saved = request(r -> ws.updateLead("anika", set, key, r));
            assertEquals(version + 1, saved.getInt("version"));
            assertEquals("sd-04", saved.getString("avatarId"));
            assertEquals(version + 1, request(r -> ws.updateLead("anika", set, key, r)).getInt("version"));
            DemoWorkspace reopened = new DemoWorkspace(c, c.getSharedPreferences(file, Context.MODE_PRIVATE));
            assertEquals("sd-04", request(r -> reopened.lead("anika", r)).getString("avatarId"));
            assertTrue(request(r -> reopened.lead("ravi", r)).isNull("avatarId"));
            try {
                request(r -> ws.updateLead("anika", set, UUID.randomUUID().toString(), r));
                fail("Stale version accepted");
            } catch (ApiError stale) { assertEquals(409, stale.status); }
            JSONObject bad = new JSONObject().put("avatarId", "https://example.invalid/").put("expectedVersion", version + 1);
            try {
                request(r -> ws.updateLead("anika", bad, UUID.randomUUID().toString(), r));
                fail("External URL accepted");
            } catch (ApiError badKey) { assertEquals(400, badKey.status); }
            JSONObject reset = new JSONObject().put("avatarId", JSONObject.NULL).put("expectedVersion", version + 1);
            JSONObject after = request(r -> ws.updateLead("anika", reset, UUID.randomUUID().toString(), r));
            assertTrue(after.isNull("avatarId"));
            assertEquals(version + 2, after.getInt("version"));
            assertEquals(before.getString("name"), after.getString("name"));
        } finally { c.deleteSharedPreferences(file); }
    }

    @Test public void dashboardTracksCallsAndPendingTasksAcrossDemoWrites() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file = "qa-dashboard-" + UUID.randomUUID();
        try {
            DemoWorkspace workspace = new DemoWorkspace(context, context.getSharedPreferences(file, Context.MODE_PRIVATE));
            JSONObject before = request(workspace::dashboard);
            assertEquals(4, before.getJSONObject("coverage").getInt("totalLeads"));
            assertEquals(1, before.getJSONObject("facts").getInt("highPriorityLeads"));
            assertEquals("anika", before.getJSONArray("priority").getJSONObject(0).getString("leadId"));
            JSONObject call = new JSONObject().put("type", "call").put("outcome", "Connected").put("expectedVersion", 2);
            request(r -> workspace.addActivity("anika", call, UUID.randomUUID().toString(), r));
            JSONObject done = new JSONObject().put("expectedVersion", 1).put("state", "Completed").put("comment", "Connected");
            request(r -> workspace.updateTask("callback", done, UUID.randomUUID().toString(), r));
            JSONObject after = request(workspace::dashboard);
            assertEquals(2, after.getJSONObject("facts").getInt("pendingTasks"));
            assertEquals(1, after.getJSONObject("facts").getInt("calls14"));
            assertEquals(1, after.getJSONObject("facts").getInt("connected14"));
            assertEquals(14, after.getJSONArray("trend").length());
            assertEquals(1, after.getJSONArray("trend").getJSONObject(13).getInt("calls"));
        } finally {
            context.deleteSharedPreferences(file);
        }
    }

    @Test public void scopedLeadDetailsRetainFieldsAndOmitPrivateTasks() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file = "qa-lead-details-" + UUID.randomUUID();
        try {
            DemoWorkspace workspace = new DemoWorkspace(context, context.getSharedPreferences(file, Context.MODE_PRIVATE));
            JSONObject lead = request(r -> workspace.lead("anika", r));
            assertEquals("anika@northline.example", lead.getString("email"));
            assertEquals(2, lead.getJSONObject("customFields").getJSONArray("cf_channels").length());
            JSONObject patch = new JSONObject().put("expectedVersion", lead.getInt("version"))
                    .put("stage", "Won").put("zone", "West")
                    .put("customFields", new JSONObject().put("cf_rollout", "Four studios"));
            JSONObject saved = request(r -> workspace.updateLead("anika", patch, UUID.randomUUID().toString(), r));
            assertEquals("West", saved.getString("zone"));
            assertEquals(2, saved.getJSONObject("customFields").getJSONArray("cf_channels").length());
            JSONObject journey = request(r -> workspace.leadCollection("anika", LeadCollection.JOURNEY, null, r));
            assertTrue(journey.getBoolean("historyComplete"));
            assertEquals("Qualified", journey.getJSONArray("items").getJSONObject(0).getString("from"));
            assertEquals("Won", journey.getJSONArray("items").getJSONObject(0).getString("to"));
            JSONArray tasks = request(r -> workspace.leadCollection("anika", LeadCollection.TASKS, null, r)).getJSONArray("items");
            assertEquals(1, tasks.length());
            assertEquals("anika", tasks.getJSONObject(0).getString("leadId"));
            assertEquals(1, request(r -> workspace.leads("all", "Four studios", null, r)).getJSONArray("items").length());
            assertTrue(request(r -> workspace.leadScore("anika", r)).getJSONArray("factors").length() > 0);
        } finally { context.deleteSharedPreferences(file); }
    }

    @Test public void directoryGroupsActiveCompaniesAndPagesOnlyExactMembers() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file = "qa-companies-" + UUID.randomUUID();
        SharedPreferences storage = context.getSharedPreferences(file, Context.MODE_PRIVATE);
        try {
            org.json.JSONArray leads = new org.json.JSONArray();
            for (int i = 0; i < 26; i++)
                leads.put(new JSONObject().put("name", "Member " + i).put("company", i == 0 ? " ACME " : "Acme"));
            leads.put(new JSONObject().put("name", "Different firm").put("company", "Acme North"));
            leads.put(new JSONObject().put("name", "Historical").put("company", "Acme Old").put("archived", true));
            assertTrue(storage.edit().putString("records", new JSONObject().put("leads", leads).toString()).commit());
            DemoWorkspace workspace = new DemoWorkspace(context, storage);
            org.json.JSONArray names = request(r -> workspace.companies("aC", "", r)).getJSONArray("items");
            assertEquals(2, names.length());
            assertEquals("acme", names.getJSONObject(0).getString("key"));
            assertEquals("acme north", names.getJSONObject(1).getString("key"));
            JSONObject first = request(r -> workspace.companyLeads("acme", "", r));
            assertEquals(25, first.getJSONArray("items").length());
            JSONObject last = request(r -> workspace.companyLeads("acme", first.optString("nextCursor"), r));
            assertEquals(1, last.getJSONArray("items").length());
            assertTrue(last.isNull("nextCursor"));
        } finally {
            context.deleteSharedPreferences(file);
        }
    }

    @Test
    public void uncertainSaveReplaysAfterReopenAndStaleWriteIsRejected() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file = "qa-workspace-" + UUID.randomUUID();
        SharedPreferences storage = context.getSharedPreferences(file, Context.MODE_PRIVATE);
        try {
            DemoWorkspace first = new DemoWorkspace(context, storage);
            JSONObject lead = request(r -> first.lead("anika", r));
            JSONObject input = new JSONObject()
                                       .put("type", "note")
                                       .put("notes", "A fictional test note")
                                       .put("expectedVersion", lead.getInt("version"));
            String key = UUID.randomUUID().toString();
            JSONObject saved = request(r -> first.addActivity("anika", input, key, r));
            DemoWorkspace reopened = new DemoWorkspace(context, storage);
            JSONObject replayed = request(r -> reopened.addActivity("anika", input, key, r));
            assertEquals(saved.getJSONObject("activity").getString("id"),
                    replayed.getJSONObject("activity").getString("id"));
            try {
                request(r -> reopened.addActivity("anika", input, UUID.randomUUID().toString(), r));
                fail("A stale version must be rejected");
            } catch (ApiError e) {
                assertEquals("STALE_VERSION", e.code);
            }
            assertEquals(
                    2, request(r -> reopened.activities("anika", null, r)).getJSONArray("items").length());
            JSONObject changedBody = new JSONObject(input.toString()).put("notes", "Changed after submit");
            try {
                request(r -> reopened.addActivity("anika", changedBody, key, r));
                fail("An idempotency key must identify one save");
            } catch (ApiError e) {
                assertEquals("IDEMPOTENCY_CONFLICT", e.code);
            }
        } finally {
            context.deleteSharedPreferences(file);
        }
    }

    @Test
    public void demoRejectsIncompleteEnquiriesAndPersistsTheSelectedDate() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file = "qa-workspace-" + UUID.randomUUID();
        try {
            DemoWorkspace workspace = new DemoWorkspace(context, context.getSharedPreferences(file, Context.MODE_PRIVATE));
            JSONObject body = new JSONObject().put("name", "Test enquiry").put("enquiryDate", "2026-12-11");
            try {
                request(r -> workspace.createLead(body, UUID.randomUUID().toString(), r));
                fail("A manual enquiry requires a phone");
            } catch (ApiError e) { assertEquals("PHONE_REQUIRED", e.code); }
            for (String invalid : new String[]{"123456", "1234567890123456", "555+1234567", "+1 ext 2345678"}) {
                body.put("phone", invalid);
                try {
                    request(r -> workspace.createLead(body, UUID.randomUUID().toString(), r));
                    fail("Reject an invalid phone");
                } catch (ApiError e) { assertEquals("PHONE", e.code); }
            }
            body.put("phone", "+1 202 555-0126").remove("enquiryDate");
            try {
                request(r -> workspace.createLead(body, UUID.randomUUID().toString(), r));
                fail("A manual enquiry requires its date");
            } catch (ApiError e) { assertEquals("REQUIRED", e.code); }
            body.put("enquiryDate", "2026-12-11");
            JSONObject saved = request(r -> workspace.createLead(body, UUID.randomUUID().toString(), r));
            assertEquals("2026-12-11", saved.getString("enquiryDate"));
        } finally { context.deleteSharedPreferences(file); }
    }

    @Test public void demoPreferencesPersistWithoutLiveWorkspaceAccess() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file = "qa-settings-" + UUID.randomUUID();
        SharedPreferences storage = context.getSharedPreferences(file, Context.MODE_PRIVATE);
        try {
            DemoWorkspace workspace = new DemoWorkspace(context, storage);
            SettingsResource personal = SettingsResource.PREFERENCES;
            JSONObject theme = new JSONObject().put("appearance", "dark").put("timezone", "Pacific/Auckland");
            request(r -> workspace.updateSettings(personal, theme, r));
            JSONObject reminders = new JSONObject().put("moveWeekends", true);
            request(r -> workspace.updateSettings(personal, reminders, r));
            JSONObject restored = new DemoWorkspace(context, storage).profile().getJSONObject("preferences");
            assertEquals("dark", restored.getString("appearance"));
            assertEquals("Pacific/Auckland", restored.getString("timezone"));
            assertTrue(restored.getBoolean("moveWeekends"));
            try {
                request(r -> workspace.updateSettings(SettingsResource.POLICY, new JSONObject(), r));
                fail("Demo must not expose live admin settings");
            } catch (ApiError error) { assertEquals(403, error.status); }
        } finally { context.deleteSharedPreferences(file); }
    }

    @Test
    public void linkedTaskKeepsItsCompletionAndReopeningComments() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file = "qa-workspace-" + UUID.randomUUID();
        try {
            DemoWorkspace workspace =
                    new DemoWorkspace(context, context.getSharedPreferences(file, Context.MODE_PRIVATE));
            JSONObject input = new JSONObject()
                                       .put("leadId", "anika")
                                       .put("title", "Review the proposal")
                                       .put("kind", "outreach")
                                       .put("dueAt", "2030-01-01T12:00:00Z");
            JSONObject task = request(r -> workspace.createTask(input, UUID.randomUUID().toString(), r));
            String id = task.getString("id");
            JSONObject complete = new JSONObject()
                                          .put("expectedVersion", task.getInt("version"))
                                          .put("state", "Completed")
                                          .put("comment", "Proposal reviewed");
            JSONObject done = request(r
                    -> workspace.updateSharedTask("anika", id, complete, UUID.randomUUID().toString(), r));
            assertEquals("Completed", done.getString("state"));
            assertTrue(done.has("completedAt"));
            JSONObject reopen = new JSONObject()
                                        .put("expectedVersion", done.getInt("version"))
                                        .put("state", "Pending")
                                        .put("comment", "Prepare the revision");
            JSONObject reopened =
                    request(r -> workspace.updateTask(id, reopen, UUID.randomUUID().toString(), r));
            assertEquals("Pending", reopened.getString("state"));
            assertFalse(reopened.has("completedAt"));
            assertEquals("Proposal reviewed",
                    reopened.getJSONArray("changeHistory").getJSONObject(0).getString("comment"));
            assertEquals("Reopened",
                    reopened.getJSONArray("changeHistory").getJSONObject(1).getString("action"));
        } finally {
            context.deleteSharedPreferences(file);
        }
    }
}
