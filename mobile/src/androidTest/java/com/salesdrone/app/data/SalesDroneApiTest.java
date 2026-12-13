package com.salesdrone.app.data;

import android.net.Uri;
import android.os.Looper;

import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class SalesDroneApiTest {
    private final TestAuthorization auth = new TestAuthorization();
    private final ArrayDeque<Reply> replies = new ArrayDeque<>();
    private final List<RecordedConnection> requests = new ArrayList<>();
    private final SalesDroneApi api = new SalesDroneApi("contract-test", auth, url -> {
        Reply reply = replies.poll();
        if (reply == null) throw new IOException("Unexpected request");
        RecordedConnection connection = new RecordedConnection(url, reply);
        requests.add(connection);
        return connection;
    });

    @Test public void dashboardUsesTheWebSnapshotAndAnExplicitEmptyInsightsRequest() throws Exception {
        ok();
        call(api::dashboard);
        assertEquals(1, requests.size());
        assertEquals("GET", requests.get(0).getRequestMethod());
        assertEquals("/api/v1/dashboard", requests.get(0).getURL().getPath());
        ok();
        call(api::dashboardInsights);
        RecordedConnection brief = requests.get(1);
        assertEquals("POST", brief.getRequestMethod());
        assertEquals("/api/v1/dashboard/insights", brief.getURL().getPath());
        assertEquals("{}", brief.output.toString("UTF-8"));
        for (RecordedConnection connection : requests) {
            assertEquals("Bearer test-id", connection.getRequestProperty("Authorization"));
            assertEquals("test-attestation", connection.getRequestProperty("X-Firebase-AppCheck"));
        }
    }

    @Test public void searchAndCursorAreEncodedForOneAuthenticatedOrigin() throws Exception {
        ok();
        assertTrue(call(r -> api.leads("phone", "+91 123 & 45", "p/+==?", r)).getBoolean("ok"));
        RecordedConnection call = requests.get(0);
        Uri uri = Uri.parse(call.getURL().toString());
        assertEquals("https", uri.getScheme());
        assertEquals("contract-test.firebaseapp.com", uri.getHost());
        assertEquals("/api/v1/leads", uri.getPath());
        assertEquals("phone", uri.getQueryParameter("field"));
        assertEquals("+91 123 & 45", uri.getQueryParameter("search"));
        assertEquals("p/+==?", uri.getQueryParameter("cursor"));
        assertEquals("GET", call.getRequestMethod());
        assertEquals("Bearer test-id", call.getRequestProperty("Authorization"));
        assertEquals("test-attestation", call.getRequestProperty("X-Firebase-AppCheck"));
        assertNull(call.getRequestProperty("Idempotency-Key"));
        assertFalse(call.getInstanceFollowRedirects());
        assertTrue(call.closed);
    }

    @Test public void stageAndMailboxKeepTheirFiltersAcrossCursorPages() throws Exception {
        ok();
        ok();
        call(r -> api.leadsByStage("name", "Anika", "Meeting booked", "next/+", r));
        Uri leads = Uri.parse(requests.get(0).getURL().toString());
        assertEquals("/api/v1/leads", leads.getPath());
        assertEquals("Meeting booked", leads.getQueryParameter("stage"));
        assertEquals("Anika", leads.getQueryParameter("search"));
        assertEquals("next/+", leads.getQueryParameter("cursor"));
        call(r -> api.emailThreads("unread", "next/+", r));
        Uri inbox = Uri.parse(requests.get(1).getURL().toString());
        assertEquals("/api/v1/email/threads", inbox.getPath());
        assertEquals("unread", inbox.getQueryParameter("filter"));
        assertEquals("next/+", inbox.getQueryParameter("cursor"));
        assertEquals("GET", requests.get(1).getRequestMethod());
    }

    @Test public void createSendsSelectedEnquiryDateAndFormattedPhone() throws Exception {
        ok();
        JSONObject customFields = new JSONObject().put("cf_territory", "North");
        JSONObject body = LeadCreateInput.build(" Example Rep ", " Fictional QA ", " +1 (202) 555-0126 ",
                java.time.LocalDate.of(2026, 12, 11), customFields);
        String key = "edf14cd0-f411-4656-b9e7-5c2c3be19117";
        call(r -> api.createLead(body, key, r));
        RecordedConnection request = requests.get(0);
        assertEquals("POST", request.getRequestMethod());
        assertEquals("/api/v1/leads", request.getURL().getPath());
        assertEquals(key, request.getRequestProperty("Idempotency-Key"));
        JSONObject sent = new JSONObject(request.output.toString("UTF-8"));
        assertEquals("2026-12-11", sent.getString("enquiryDate"));
        assertEquals("+1 (202) 555-0126", sent.getString("phone"));
        assertEquals("Example Rep", sent.getString("name"));
        assertEquals("Fictional QA", sent.getString("company"));
        assertEquals("North", sent.getJSONObject("customFields").getString("cf_territory"));
    }

    @Test public void rejectedAttestationRetriesSameReviewedActivityWithFreshTokens() throws Exception {
        error(403, "APP_CHECK");
        ok();
        JSONObject body = new JSONObject().put("type", "call").put("outcome", "Connected").put("notes", "Reviewed summary").put("expectedVersion", 17);
        call(r -> api.addActivity("lead-1", body, "bfd68672-dc4c-4782-aa01-7db15165ad5f", r));
        assertEquals(2, requests.size());
        assertEquals(List.of(false, true), auth.refreshes);
        for (RecordedConnection conn : requests) {
            assertEquals("/api/v1/leads/lead-1/activities", conn.getURL().getPath());
            assertEquals("POST", conn.getRequestMethod());
            assertEquals("bfd68672-dc4c-4782-aa01-7db15165ad5f", conn.getRequestProperty("Idempotency-Key"));
            assertEquals(body.toString(), conn.output.toString("UTF-8"));
        }
        assertEquals("Bearer refreshed-id", requests.get(1).getRequestProperty("Authorization"));
        assertEquals("refreshed-attestation", requests.get(1).getRequestProperty("X-Firebase-AppCheck"));
    }

    @Test public void companyDirectoryAndExactMembershipEncodeTheirOwnCursorAndCriteria() throws Exception {
        String name = "North & \"West\"";
        ok();
        call(r -> api.companies("North &", "next/+=", r));
        Uri directory = Uri.parse(requests.get(0).getURL().toString());
        assertEquals("/api/v1/companies", directory.getPath());
        assertEquals("North &", directory.getQueryParameter("search"));
        assertEquals("next/+=", directory.getQueryParameter("cursor"));
        ok();
        call(r -> api.companyLeads(name, "member/+=", r));
        Uri members = Uri.parse(requests.get(1).getURL().toString());
        assertEquals("/api/v1/leads", members.getPath());
        org.json.JSONArray filters = new org.json.JSONArray(members.getQueryParameter("filters"));
        assertEquals(1, filters.length());
        assertEquals("company", filters.getJSONObject(0).getString("field"));
        assertEquals("exact", filters.getJSONObject(0).getString("op"));
        assertEquals(name, filters.getJSONObject(0).getString("value"));
        assertEquals("member/+=", members.getQueryParameter("cursor"));
        assertNull(members.getQueryParameter("search"));
    }

    @Test public void settingsUseCurrentIdentityAndVersionedRoutes() throws Exception {
        replies.add(new Reply(200, "{\"preferences\":{\"timezone\":\"Asia/Kolkata\"}}", null));
        assertEquals("Asia/Kolkata", call(r -> api.readSettings(WorkspaceApi.SettingsResource.PREFERENCES, r)).getString("timezone"));
        ok();
        JSONObject edit = new JSONObject().put("moveWeekends", true);
        call(r -> api.updateSettings(WorkspaceApi.SettingsResource.PREFERENCES, edit, r));
        assertEquals("/api/v1/me", requests.get(1).getURL().getPath());
        assertEquals(edit.toString(), requests.get(1).output.toString("UTF-8"));
        for (WorkspaceApi.SettingsResource resource : new WorkspaceApi.SettingsResource[]{WorkspaceApi.SettingsResource.EMAIL, WorkspaceApi.SettingsResource.POLICY}) {
            ok();
            call(r -> api.readSettings(resource, r));
            error(409, "STALE_VERSION");
            JSONObject body = new JSONObject().put("expectedVersion", 7);
            assertEquals(409, expectError(r -> api.updateSettings(resource, body, r)).status);
            RecordedConnection request = requests.get(requests.size() - 1);
            assertEquals(resource == WorkspaceApi.SettingsResource.EMAIL ? "/api/v1/email/preferences" : "/api/v1/workspace-settings", request.getURL().getPath());
            assertEquals("PATCH", request.getRequestMethod());
            assertEquals(body.toString(), request.output.toString("UTF-8"));
            assertNotNull(request.getRequestProperty("X-Firebase-AppCheck"));
        }
    }

    @Test public void notificationPagesAndReadUpdatesUseTheScopedEndpoint() throws Exception {
        ok();
        call(r -> api.notifications("next+page/2", r));
        assertEquals("/api/v1/notifications", requests.get(0).getURL().getPath());
        assertEquals("cursor=next%2Bpage%2F2", requests.get(0).getURL().getQuery());
        ok();
        call(r -> api.setNotificationRead("inbox-1", true, r));
        RecordedConnection update = requests.get(1);
        assertEquals("/api/v1/notifications/inbox-1", update.getURL().getPath());
        assertEquals("PATCH", update.getRequestMethod());
        assertTrue(new JSONObject(update.output.toString("UTF-8")).getBoolean("read"));
        error(404, "NOT_FOUND");
        assertEquals(404, expectError(r -> api.task("no-longer-visible", r)).status);
    }

    @Test public void staleSharedTaskDoesNotRetryAndPropagatesServerConflict() throws Exception {
        error(409, "STALE_VERSION");
        JSONObject patch = new JSONObject().put("state", "Completed").put("expectedVersion", 4);
        ApiError failure = expectError(r -> api.updateSharedTask("lead-1", "shared-task", patch, "83b61b76-403d-4298-965e-e68294b41155", r));
        assertEquals(409, failure.status);
        assertEquals("STALE_VERSION", failure.code);
        assertEquals(1, requests.size());
        assertEquals("/api/v1/leads/lead-1/tasks/shared-task", requests.get(0).getURL().getPath());
        assertEquals("PATCH", requests.get(0).getRequestMethod());
        assertEquals(patch.toString(), requests.get(0).output.toString("UTF-8"));
    }

    @Test public void changedAccountCannotSendOrReceiveAnotherAccountsResponse() throws Exception {
        auth.onTokens = () -> auth.active = false;
        assertEquals("SESSION_CHANGED", expectError(r -> api.lead("lead-1", r)).code);
        assertTrue(requests.isEmpty());
        auth.active = true;
        auth.onTokens = null;
        replies.add(new Reply(200, "{\"accountData\":true}", () -> auth.active = false));
        assertEquals("SESSION_CHANGED", expectError(r -> api.lead("lead-1", r)).code);
        assertEquals(1, requests.size());
    }

    @Test public void networkAmbiguityDoesNotAutomaticallyResendAWrite() throws Exception {
        replies.add(new Reply(0, "", null));
        JSONObject body = new JSONObject().put("title", "Follow up").put("dueAt", "2026-12-15T09:00:00Z");
        assertEquals("NETWORK_ERROR", expectError(r -> api.createTask(body, "64eb9b12-5a8b-409a-8269-f5e0026fb92e", r)).code);
        assertEquals(1, requests.size());
        assertEquals(body.toString(), requests.get(0).output.toString("UTF-8"));
        assertEquals(List.of(false), auth.refreshes);
    }

    @Test public void scopedLeadCollectionsPreserveCursorAndEncodeTheLeadId() throws Exception {
        for (WorkspaceApi.LeadCollection collection : WorkspaceApi.LeadCollection.values()) {
            ok();
            call(r -> api.leadCollection("qa lead", collection, "opaque+cursor", r));
            URL url = requests.get(requests.size() - 1).getURL();
            assertEquals("/api/v1/leads/qa%20lead/" + collection.path, url.getPath());
            assertEquals("cursor=opaque%2Bcursor", url.getQuery());
        }
        ok();
        call(r -> api.leadScore("qa lead", r));
        assertEquals("/api/v1/leads/qa%20lead/score", requests.get(requests.size() - 1).getURL().getPath());
    }
    @Test public void invalidRecordRouteStopsBeforeSendingCredentials() throws Exception {
        assertEquals("INVALID_ROUTE", expectError(r -> api.activities("../another", null, r)).code);
        assertTrue(requests.isEmpty());
        assertTrue(auth.refreshes.isEmpty());
    }

    @Test public void workspaceOperationsUseTheNativeSessionAndPreserveIdempotency() throws Exception {
        ok();
        JSONObject body = new JSONObject().put("question","Synthetic workspace question");
        call(r -> api.workspaceRequest(WorkspaceTool.ASSISTANT,"POST","/lead-assistant/conversations/test/questions",body,"test-key",r));
        RecordedConnection request = requests.get(0);
        assertEquals("/api/v1/lead-assistant/conversations/test/questions",request.getURL().getPath());
        assertEquals("test-key", request.getRequestProperty("Idempotency-Key"));
        assertNotNull(request.getRequestProperty("X-Firebase-AppCheck"));
        assertEquals(body.toString(),request.output.toString("UTF-8"));
        assertEquals(400,expectError(r -> api.workspaceRequest(WorkspaceTool.TEAM,"POST","/imports/preview",body,"key",r)).status);
        assertEquals(1,requests.size());
    }

    @Test public void fileTransferPreservesBytesAndUsesTheRegisteredApiOrigin() throws Exception {
        ok();
        byte[] payload = new byte[]{0,(byte)255,7,10};
        CountDownLatch done = new CountDownLatch(1);
        String[] response = {null};
        api.fileContent("lead-a","file-b",payload,new Result<>() {
            public void success(byte[] value) { response[0]=new String(value, StandardCharsets.UTF_8); done.countDown(); }
            public void failure(ApiError e) { done.countDown(); }
        });
        assertTrue(done.await(5,TimeUnit.SECONDS));
        assertEquals("{\"ok\":true}",response[0]);
        RecordedConnection sent=requests.get(0);
        assertEquals("PUT",sent.getRequestMethod());
        assertArrayEquals(payload,sent.output.toByteArray());
        assertEquals("application/octet-stream",sent.getRequestProperty("Content-Type"));
        assertEquals("/api/v1/leads/lead-a/attachments/file-b/content",sent.getURL().getPath());
        assertNotNull(sent.getRequestProperty("X-Firebase-AppCheck"));
    }

    private static JSONObject membership(String user, int version, String revision) throws Exception {
        return new JSONObject().put("identity", new JSONObject().put("uid", user))
                .put("member", new JSONObject().put("version", version).put("scope", "assigned")
                        .put("active", true).put("accessPolicyVersion", 1))
                .put("workspaceRevision", revision);
    }

    @Test public void tenReadsUseOneRequestAndEditsCannotChangeCachedJson() throws Exception {
        api.verified(membership("user", 1, "a"));
        replies.add(new Reply(200, "{\"items\":[{\"name\":\"original\"}]}", null));
        Operation list = r -> api.leads("name", "", null, r);
        call(list).getJSONArray("items").getJSONObject(0).put("name", "edited");
        for (int i = 0; i < 9; i++)
            assertEquals("original", call(list).getJSONArray("items").getJSONObject(0).getString("name"));
        assertEquals(1, requests.size());
        assertEquals(1, auth.refreshes.size());
        ok(); call(api::dashboardInsights);
        call(list);
        assertEquals(2, requests.size());
        ok(); call(r -> api.addActivity("abc", new JSONObject(), "save", r));
        ok(); call(list);
        assertEquals(4, requests.size());
        api.invalidateReads();
        ok(); call(list);
        assertEquals(5, requests.size());
    }

    @Test public void profileChecksAndAccessChangesCannotReturnAnOldSnapshot() throws Exception {
        api.verified(membership("user", 1, "a"));
        ok(); call(api::dashboard);
        ok(); call(api::profile);
        assertEquals("includeCacheRevision=1", requests.get(1).getURL().getQuery());
        api.verified(membership("user", 1, "a"));
        call(api::dashboard);
        assertEquals(2, requests.size());
        api.verified(membership("user", 1, "b"));
        ok(); call(api::dashboard);
        api.verified(membership("user", 2, "b"));
        assertFalse(api.sameAccess(membership("user", 1, "b")));
        ok(); call(api::dashboard);
        api.verified(membership("other", 2, "b"));
        ok(); call(api::dashboard);
        assertEquals(5, requests.size());
        auth.active = false;
        assertEquals("SESSION_CHANGED", expectError(api::dashboard).code);
        assertEquals(5, requests.size());
    }

    @Test public void deniedMalformedAndAmbiguousCallsNeverPoisonTheNextRead() throws Exception {
        api.verified(membership("user", 1, "a"));
        replies.add(new Reply(200, "bad-json", null));
        assertEquals("INVALID_RESPONSE", expectError(api::dashboard).code);
        ok(); call(api::dashboard);
        error(0, "TIMEOUT");
        assertEquals("NETWORK_ERROR", expectError(r -> api.createTask(new JSONObject(), "save", r)).code);
        ok(); call(api::dashboard);
        error(403, "DENIED");
        assertEquals(403, expectError(r -> api.lead("hidden", r)).status);
        ok(); call(api::dashboard);
        ok(); call(api::dashboard);
        assertEquals(7, requests.size());
    }

    @Test public void searchesCursorsDetailsAndInboxAreAlwaysFresh() throws Exception {
        api.verified(membership("user", 1, "a"));
        for (int i = 0; i < 2; i++) {
            ok(); call(r -> api.leads("name", "query", null, r));
            ok(); call(r -> api.tasks("next", r));
            ok(); call(r -> api.companies("query", null, r));
            ok(); call(r -> api.lead("lead", r));
            ok(); call(r -> api.notifications(null, r));
        }
        assertEquals(10, requests.size());
    }

    @Test public void concurrentReadsShareOneRequestAndRejectThePreWriteResult() throws Exception {
        api.verified(membership("user", 1, "a"));
        CountDownLatch started = new CountDownLatch(1), resume = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(2);
        List<JSONObject> results = new ArrayList<>();
        replies.add(new Reply(200, "{\"old\":true}", () -> {
            started.countDown();
            try { resume.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }));
        Result<JSONObject> callback = new Result<>() {
            public void success(JSONObject value) { results.add(value); done.countDown(); }
            public void failure(ApiError error) { done.countDown(); }
        };
        api.dashboard(callback);
        assertTrue(started.await(5, TimeUnit.SECONDS));
        api.dashboard(callback);
        ok(); call(r -> api.updateLead("abc", new JSONObject(), "save", r));
        replies.add(new Reply(200, "{\"new\":true}", null));
        resume.countDown();
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(2, results.size());
        for (JSONObject result : results) assertTrue(result.getBoolean("new"));
        assertTrue(call(api::dashboard).getBoolean("new"));
        assertEquals(3, requests.size());
    }

    @Test public void cacheExpiresAndSkipsOversizeBodies() throws Exception {
        java.util.concurrent.atomic.AtomicLong time = new java.util.concurrent.atomic.AtomicLong(100);
        WorkspaceReadCache cache = new WorkspaceReadCache(time::get);
        cache.verified(membership("user", 1, "a"));
        Uri url = Uri.parse("https://example.test/api/v1/companies");
        long stamp = cache.generation(), ttl = WorkspaceReadCache.lifetime(url);
        int[] loads = {0};
        WorkspaceReadCache.Loader load = () -> ("{\"n\":" + (++loads[0]) + "}").getBytes(StandardCharsets.UTF_8);
        assertEquals(1, cache.read(url, ttl, stamp, load).getInt("n"));
        time.addAndGet(14_999);
        assertEquals(1, cache.read(url, ttl, stamp, load).getInt("n"));
        time.incrementAndGet();
        assertEquals(2, cache.read(url, ttl, stamp, load).getInt("n"));
        Uri dashboard = Uri.parse("https://example.test/api/v1/dashboard");
        byte[] huge = ("{\"value\":\"" + "x".repeat(2 * 1024 * 1024) + "\"}").getBytes(StandardCharsets.UTF_8);
        cache.read(dashboard, 30_000, stamp, () -> huge);
        assertEquals(3, cache.read(dashboard, 30_000, stamp, load).getInt("n"));
    }

    private void ok() { replies.add(new Reply(200, "{\"ok\":true}", null)); }

    private void error(int status, String code) {
        replies.add(new Reply(status, "{\"error\":{\"code\":\"" + code + "\",\"message\":\"Test response\"}}", null));
    }

    private interface Operation { void run(Result<JSONObject> result); }

    private static JSONObject call(Operation operation) throws Exception {
        CountDownLatch complete = new CountDownLatch(1);
        JSONObject[] value = {null};
        ApiError[] error = {null};
        boolean[] onMain = {false};
        operation.run(new Result<>() {
            private void done() {
                onMain[0] = Looper.myLooper() == Looper.getMainLooper();
                complete.countDown();
            }
            public void success(JSONObject response) { value[0] = response; done(); }
            public void failure(ApiError failure) { error[0] = failure; done(); }
        });
        assertTrue("Timed out waiting for live client", complete.await(10, TimeUnit.SECONDS));
        assertTrue("UI callback must run on the main thread", onMain[0]);
        if (error[0] != null) throw error[0];
        return value[0];
    }

    private static ApiError expectError(Operation operation) throws Exception {
        try {
            call(operation);
            throw new AssertionError("Expected API failure");
        } catch (ApiError expected) {
            return expected;
        }
    }

    private static final class TestAuthorization implements SalesDroneApi.Authorization {
        volatile boolean active = true;
        Runnable onTokens;
        final List<Boolean> refreshes = new ArrayList<>();
        public boolean current() { return active; }
        public String[] tokens(boolean refresh) {
            refreshes.add(refresh);
            if (onTokens != null) onTokens.run();
            return refresh ? new String[]{"refreshed-id", "refreshed-attestation"}
                    : new String[]{"test-id", "test-attestation"};
        }
    }

    private static final class Reply {
        final int status;
        final byte[] body;
        final Runnable afterSend;
        Reply(int status, String text, Runnable afterSend) {
            this.status = status;
            this.body = text.getBytes(StandardCharsets.UTF_8);
            this.afterSend = afterSend;
        }
    }

    private static final class RecordedConnection extends HttpURLConnection {
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        final Reply reply;
        boolean closed;
        RecordedConnection(URL url, Reply reply) { super(url); this.reply = reply; }
        @Override public void setRequestMethod(String value) { this.method = value; }
        @Override public OutputStream getOutputStream() { return output; }
        @Override public int getResponseCode() throws IOException {
            if (reply.afterSend != null) reply.afterSend.run();
            if (reply.status == 0) throw new IOException("Connection interrupted after dispatch");
            return reply.status;
        }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(reply.body); }
        @Override public InputStream getErrorStream() { return new ByteArrayInputStream(reply.body); }
        @Override public void disconnect() { closed = true; }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { }
    }
}
