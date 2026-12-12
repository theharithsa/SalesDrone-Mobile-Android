package com.salesdrone.app.telemetry;

import android.os.Bundle;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ProductAnalyticsTest {
    private final List<String> names = new ArrayList<>();
    private final List<Bundle> parameters = new ArrayList<>();
    private final ProductAnalytics.Events events = new ProductAnalytics.Events((name, params) -> {
        names.add(name);
        parameters.add(params);
    });

    @Test public void payloadsUseOnlyProductVocabulary() {
        events.allow(true);
        events.screen(ProductAnalytics.Screen.SHARED_MESSAGE_REVIEW, true);
        events.googleLogin();
        events.apiResponse(Telemetry.Operation.ADD_ACTIVITY, 201);
        events.apiResponse(Telemetry.Operation.SEARCH, 0);
        events.record(ProductAnalytics.Event.LEAD_SEARCHED, false);

        assertEquals(Arrays.asList("screen_view", "login", "crm_api_response", "crm_api_response",
                "lead_searched"), names);
        assertParameters(0, "workspace_mode", "demo", "screen_name", "shared_message_review",
                "screen_class", "MainActivity");
        assertParameters(1, "workspace_mode", "live", "method", "google");
        assertParameters(2, "workspace_mode", "live", "crm_operation", "lead.activity.add",
                "response_class", "2xx");
        assertParameters(3, "workspace_mode", "live", "crm_operation", "leads.list",
                "response_class", "transport_failure");
        assertParameters(4, "workspace_mode", "live");
    }

    @Test public void writeCompletionIsSingleUseAndScopedToCollectionAndAccount() {
        events.allow(true);
        ProductAnalytics.Completion oldConsent = events.begin(ProductAnalytics.Event.COMMENT_SAVED, true);
        events.allow(false);
        ProductAnalytics.Completion disabled = events.begin(ProductAnalytics.Event.COMMENT_SAVED, true);
        events.screen(ProductAnalytics.Screen.TODAY, true);
        events.googleLogin();
        events.apiResponse(Telemetry.Operation.LEAD, 403);
        events.record(ProductAnalytics.Event.DIALER_OPENED, true);
        events.allow(true);
        oldConsent.success();
        disabled.success();
        ProductAnalytics.Completion oldAccount = events.begin(ProductAnalytics.Event.COMMENT_SAVED, false);
        events.invalidatePending();
        oldAccount.success();
        assertTrue(names.isEmpty());

        ProductAnalytics.Completion confirmed = events.begin(ProductAnalytics.Event.COMMENT_SAVED, false);
        confirmed.success();
        confirmed.success();
        assertEquals(Arrays.asList("comment_saved"), names);
        assertParameters(0, "workspace_mode", "live");
    }

    @Test public void reviewEventsKeepTheirWorkspaceAndDropPendingWritesOnExit() {
        events.allow(true);
        events.reviewWorkspace(true);
        events.record(ProductAnalytics.Event.COMMENT_SAVED, false);
        var pending = events.begin(ProductAnalytics.Event.LEAD_UPDATED, false);
        events.reviewWorkspace(false);
        pending.success();
        events.record(ProductAnalytics.Event.LEAD_SEARCHED, true);
        assertEquals(Arrays.asList("comment_saved", "lead_searched"), names);
        assertParameters(0, "workspace_mode", "review");
        assertParameters(1, "workspace_mode", "demo");
    }

    private void assertParameters(int index, String... keyValues) {
        Bundle actual = parameters.get(index);
        HashSet<String> expectedKeys = new HashSet<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            expectedKeys.add(keyValues[i]);
            assertEquals(keyValues[i + 1], actual.getString(keyValues[i]));
        }
        assertEquals(expectedKeys, actual.keySet());
    }
}
