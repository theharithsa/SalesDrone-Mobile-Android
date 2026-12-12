package com.salesdrone.app;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.platform.app.InstrumentationRegistry;
import com.salesdrone.app.data.ApiError;
import com.salesdrone.app.data.Result;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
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
