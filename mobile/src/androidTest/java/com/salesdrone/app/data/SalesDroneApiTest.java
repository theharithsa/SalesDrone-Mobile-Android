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

    @Test public void invalidRecordRouteStopsBeforeSendingCredentials() throws Exception {
        assertEquals("INVALID_ROUTE", expectError(r -> api.activities("../another", null, r)).code);
        assertTrue(requests.isEmpty());
        assertTrue(auth.refreshes.isEmpty());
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
