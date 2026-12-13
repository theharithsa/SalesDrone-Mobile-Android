package com.salesdrone.app.ui;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import com.salesdrone.app.MainActivity;
import com.salesdrone.app.data.ApiError;
import com.salesdrone.app.data.Result;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class WorkspaceInsightsTest {
    private final Instrumentation runner = InstrumentationRegistry.getInstrumentation();
    private Activity activity;
    private Widgets w;

    @Before public void setup() {
        activity = runner.startActivitySync(new Intent(runner.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        runner.runOnMainSync(() -> {
            w = new Widgets(activity);
            w.theme(false);
        });
    }

    @After public void close() {
        runner.runOnMainSync(activity::finish);
    }

    private static TextView label(View parent, String title) {
        ArrayList<View> matches = new ArrayList<>();
        parent.findViewsWithText(matches, title, View.FIND_VIEWS_WITH_TEXT);
        for (View view : matches)
            if (view instanceof TextView text && title.contentEquals(text.getText())) return text;
        return null;
    }

    @Test public void manualBriefUsesServerEnvelopeAndOpensTheCitedRecords() throws Exception {
        JSONObject snapshot = new JSONObject("{\"coverage\":{\"totalLeads\":326},\"insightMode\":\"manual\"}");
        JSONObject ready = new JSONObject("{\"status\":\"Ready\",\"brief\":{\"headline\":\"Call back today\","
                + "\"summary\":\"One callback is due.\",\"insights\":[{\"title\":\"Proposal\",\"detail\":\"Check terms\","
                + "\"leadIds\":[\"lead1\"],\"taskIds\":[\"task1\"]}]}}");
        runner.runOnMainSync(() -> {
            var body = w.column();
            var pending = new AtomicReference<Result<JSONObject>>();
            var opened = new ArrayList<String>();
            var insights = new WorkspaceInsights(w, snapshot, false, true, pending::set,
                    (type, id) -> opened.add(type + "/" + id));
            insights.render(body);
            assertNotNull(label(body, "326"));
            assertNull(pending.get());
            label(body, "Get insights").performClick();
            assertNull(label(body, "Get insights"));
            pending.get().success(ready);
            assertNotNull(label(body, "Call back today"));
            assertNotNull(label(body, "One callback is due."));
            label(body, "View lead").performClick();
            label(body, "Open reminder").performClick();
            assertEquals(java.util.List.of("lead/lead1", "task/task1"), opened);
        });
    }

    @Test public void automaticModeDoesNotRepeatOnRedrawOrRequestDisabledIntelligence() throws Exception {
        JSONObject snapshot = new JSONObject().put("insightMode", "automatic");
        JSONObject disabled = new JSONObject(snapshot.toString()).put("intelligenceEnabled", false);
        JSONObject processing = new JSONObject().put("status", "Processing");
        runner.runOnMainSync(() -> {
            var requests = new ArrayList<Result<JSONObject>>();
            var panel = new WorkspaceInsights(w, snapshot, false, true, requests::add, (type, id) -> {});
            panel.render(w.column());
            var body = w.column();
            panel.render(body);
            assertEquals(1, requests.size());
            requests.get(0).success(processing);
            assertNotNull(label(body, "Retry insights"));
            assertRestricted(snapshot, false);
            assertRestricted(disabled, true);
            new WorkspaceInsights(w, snapshot, true, true, requests::add, (type, id) -> {}).render(w.column());
            assertEquals(1, requests.size());
        });
    }

    private void assertRestricted(JSONObject data, boolean permitted) {
        var restricted = w.column();
        new WorkspaceInsights(w, data, false, permitted, result -> fail("Unexpected insight request"),
                (type, id) -> {}).render(restricted);
        assertNull(label(restricted, "Scored leads"));
        assertNull(label(restricted, "Get insights"));
        assertNotNull(label(restricted, "Open reminders"));
    }

    @Test public void refreshLosingAccessRemovesThePreviousBrief() throws Exception {
        JSONObject ready = new JSONObject("{\"status\":\"Ready\",\"brief\":{\"headline\":\"Contact Jamie\"}}");
        runner.runOnMainSync(() -> {
            var body = w.column();
            var pending = new AtomicReference<Result<JSONObject>>();
            new WorkspaceInsights(w, new JSONObject(), false, true, pending::set, (type, id) -> {}).render(body);
            label(body, "Get insights").performClick();
            pending.get().success(ready);
            assertNotNull(label(body, "Contact Jamie"));
            label(body, "Refresh insights").performClick();
            pending.get().failure(new ApiError(403, "FORBIDDEN", "Access changed"));
            assertNull(label(body, "Contact Jamie"));
            assertNotNull(label(body, "Access changed"));
        });
    }

    @Test public void chartUsesServerDaysAndWarnsAboutPartialCoverage() throws Exception {
        JSONObject snapshot = new JSONObject("{\"coverage\":{\"totalLeads\":230,\"leadsTruncated\":true},"
                + "\"trend\":[{\"date\":\"2026-11-30\",\"calls\":2,\"connected\":1,\"newLeads\":4},"
                + "{\"date\":\"2026-12-01\",\"calls\":3,\"connected\":2,\"newLeads\":5}]}");
        runner.runOnMainSync(() -> {
            var body = w.column();
            new WorkspaceInsights(w, snapshot, false, false, result -> fail(), (type, id) -> {}).render(body);
            assertNotNull(label(body, "230"));
            assertNotNull(label(body, "● Calls  5"));
            assertNotNull(label(body, "● New leads  9"));
            assertNotNull(label(body, "Some records are outside this snapshot. The pipeline total includes all visible leads."));
        });
    }

    @Test public void photoFollowsTheAccountAcrossHeaderAndProfile() {
        runner.runOnMainSync(() -> {
            AccountAvatar first = new AccountAvatar("Jordan Diaz");
            var header = first.view(w, 48);
            assertNotNull(label(header, "JD"));
            Bitmap image = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888);
            first.setPhoto(image);
            assertEquals(View.VISIBLE, header.getChildAt(1).getVisibility());
            var profile = first.view(w, 72);
            BitmapDrawable shown = (BitmapDrawable) ((ImageView) profile.getChildAt(1)).getDrawable();
            assertSame(image, shown.getBitmap());
            var next = new AccountAvatar("Casey Lin").view(w, 48);
            first.setPhoto(image);
            assertNotNull(label(next, "CL"));
            assertEquals(View.GONE, next.getChildAt(1).getVisibility());
            assertNull(((ImageView) next.getChildAt(1)).getDrawable());
        });
    }
}
