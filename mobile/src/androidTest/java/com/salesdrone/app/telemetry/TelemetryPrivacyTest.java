package com.salesdrone.app.telemetry;

import android.content.Context;
import android.os.Bundle;

import androidx.test.platform.app.InstrumentationRegistry;

import com.dynatrace.android.agent.Dynatrace;
import com.dynatrace.android.agent.conf.DataCollectionLevel;
import com.dynatrace.android.agent.conf.UserPrivacyOptions;

import org.junit.Assume;
import org.junit.Test;

import static org.junit.Assert.*;

/** Run each phase in a separate instrumentation process on a disposable QA emulator. */
public class TelemetryPrivacyTest {
    @Test public void privacyAndIdentity() throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        String phase = args.getString("telemetryPhase", "");
        Assume.assumeFalse("Provide a telemetryPhase on an isolated emulator", phase.isEmpty());
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        switch (phase) {
            case "fresh":
                assertPrivacy(true);
                Telemetry.action(Telemetry.Action.OPEN_TODAY);
                Telemetry.Login login = Telemetry.beginLogin();
                String account = "salesdrone-android-qa@example.invalid";
                Telemetry.identity(context, account); // Firebase listener fired before its task.
                assertTrue(login.succeeded(account));
                assertFalse("Duplicate completion", login.succeeded(account));
                Telemetry.action(Telemetry.Action.OPEN_LEADS);
                Telemetry.Login accountChange = Telemetry.beginLogin();
                Telemetry.identity(context, "salesdrone-android-switch@example.invalid");
                assertFalse(accountChange.succeeded(account));
                Telemetry.clearSession();
                Telemetry.action(Telemetry.Action.OPEN_REVIEW);
                Telemetry.Login withdrawal = Telemetry.beginLogin();
                Telemetry.setEnabled(false);
                assertFalse(withdrawal.succeeded(account));
                assertPrivacy(false);
                break;
            case "withdrawn":
                assertPrivacy(false);
                Telemetry.Login disabled = Telemetry.beginLogin();
                Telemetry.identity(context, "salesdrone-android-qa@example.invalid");
                Telemetry.setEnabled(true);
                assertFalse(disabled.failed());
                assertPrivacy(true);
                Telemetry.action(Telemetry.Action.OPEN_TASKS);
                Telemetry.clearSession();
                break;
            case "unauthenticatedRead":
                assertPrivacy(true);
                verifyUnauthorizedSessionRead();
                break;
            case "restored":
                assertPrivacy(true);
                break;
            default:
                fail("Unknown telemetryPhase");
        }
    }

    private void verifyUnauthorizedSessionRead() throws Exception {
        java.net.URL url = new java.net.URL("https://sales-drone-avinya.firebaseapp.com/api/v1/me");
        java.net.HttpURLConnection connection = (java.net.HttpURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(10000);
        Telemetry.Request request = Telemetry.begin(connection);
        int status = 0;
        try {
            status = connection.getResponseCode();
            assertTrue("The unauthenticated session endpoint must deny access", status == 401 || status == 403);
        } finally {
            request.finish(status);
            connection.disconnect();
        }
    }

    private void assertPrivacy(boolean enabled) {
        assertEquals(enabled, Telemetry.enabled());
        UserPrivacyOptions sdk = Dynatrace.getUserPrivacyOptions();
        assertEquals(enabled ? DataCollectionLevel.USER_BEHAVIOR : DataCollectionLevel.OFF,
                sdk.getDataCollectionLevel());
        assertEquals(enabled, sdk.isCrashReportingOptedIn());
        assertEquals(Boolean.valueOf(enabled), sdk.isScreenRecordOptedIn());
        assertEquals(enabled, sdk.isCrashReplayOptedIn());
    }
}
