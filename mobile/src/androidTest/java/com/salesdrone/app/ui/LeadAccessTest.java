package com.salesdrone.app.ui;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import com.salesdrone.app.MainActivity;
import com.salesdrone.app.data.ApiError;
import com.salesdrone.app.data.Result;
import com.salesdrone.app.data.WorkspaceApi;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class LeadAccessTest {
    private final Instrumentation runner = InstrumentationRegistry.getInstrumentation();
    private static final String NAME = "Scope fixture";
    private static final String PHONE = "+12025550123";

    @Test public void revokedParentHidesCachedLeadWhileWaitingAndAfterDenial() throws Exception {
        exerciseRecheck(false);
    }

    @Test public void permittedParentReturnsWithoutLoopingOnDeniedCollection() throws Exception {
        exerciseRecheck(true);
    }

    @Test @SuppressWarnings("unchecked")
    public void readOnlyReturnAndUnchangedProfileKeepPagesButChangesAndRefreshReloadToday() throws Exception {
        var now = new java.util.concurrent.atomic.AtomicLong(0);
        var version = new java.util.concurrent.atomic.AtomicLong(1);
        AtomicInteger snapshots = new AtomicInteger(), checks = new AtomicInteger(), lists = new AtomicInteger();
        JSONObject profile = new JSONObject().put("identity", new JSONObject().put("uid", "cache-test"))
                .put("workspaceRevision", "fixture")
                .put("member", new JSONObject().put("active", true)
                        .put("capabilities", new JSONArray().put("leads:read")));
        WorkspaceApi api = (WorkspaceApi) Proxy.newProxyInstance(WorkspaceApi.class.getClassLoader(),
                new Class[]{WorkspaceApi.class}, (self, method, args) -> {
                    switch (method.getName()) {
                        case "dataVersion" -> { return version.get(); }
                        case "invalidateReads" -> { version.incrementAndGet(); return null; }
                        case "sameAccess" -> { return true; }
                        case "dashboard" -> snapshots.incrementAndGet();
                        case "leads", "tasks" -> lists.incrementAndGet();
                    }
                    ((Result<JSONObject>) args[args.length - 1]).success(new JSONObject());
                    return null;
                });
        SalesUi.Host host = (SalesUi.Host) Proxy.newProxyInstance(SalesUi.Host.class.getClassLoader(),
                new Class[]{SalesUi.Host.class}, (self, method, args) -> {
                    switch (method.getName()) {
                        case "workspaceApi" -> { return api; }
                        case "restore" -> ((Result<JSONObject>) args[0]).success(profile);
                        case "revalidate" -> {
                            if (checks.incrementAndGet() == 2) version.incrementAndGet();
                            ((Result<JSONObject>) args[0]).success(profile);
                        }
                    }
                    return method.getReturnType() == boolean.class ? false : null;
                });
        Activity activity = runner.startActivitySync(new Intent(runner.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<SalesUi> ui = new AtomicReference<>();
        try {
            runner.waitForIdleSync();
            runner.runOnMainSync(() -> {
                ui.set(new SalesUi(activity, host, now::get));
                ui.get().start();
                ui.get().setForeground(true);
            });
            runner.waitForIdleSync();
            runner.runOnMainSync(() -> ui.get().returnedFromTool("", ""));
            runner.waitForIdleSync();
            assertEquals(0, checks.get());
            for (int i = 1; i <= 2; i++) {
                runner.runOnMainSync(() -> ui.get().setForeground(false));
                now.addAndGet(60_000);
                assertEquals(i - 1, checks.get());
                runner.runOnMainSync(() -> ui.get().setForeground(true));
                runner.waitForIdleSync();
                assertEquals(i, checks.get());
                assertEquals(i, snapshots.get());
                assertEquals(i * 2, lists.get());
            }
            click(activity, "Refresh");
            assertEquals(3, snapshots.get());
            assertEquals(6, lists.get());
        } finally {
            runner.runOnMainSync(() -> {
                if (ui.get() != null) ui.get().setForeground(false);
                activity.finish();
            });
        }
    }

    @SuppressWarnings("unchecked")
    private void exerciseRecheck(boolean keepParent) throws Exception {
        JSONObject lead = new JSONObject().put("id", "scope-fixture").put("name", NAME).put("phone", PHONE);
        JSONObject page = new JSONObject().put("items", new JSONArray().put(lead));
        JSONObject profile = new JSONObject().put("identity", new JSONObject().put("uid", "scope-test"))
                .put("member", new JSONObject().put("active", true).put("capabilities", new JSONArray()
                        .put("leads:read").put("leads:edit").put("activities:write")));
        AtomicReference<Result<JSONObject>> recheck = new AtomicReference<>();
        AtomicReference<Result<JSONObject>> activities = new AtomicReference<>();
        AtomicInteger parentReads = new AtomicInteger(), relatedReads = new AtomicInteger();
        WorkspaceApi api = (WorkspaceApi) Proxy.newProxyInstance(WorkspaceApi.class.getClassLoader(), new Class[]{WorkspaceApi.class}, (self, method, args) -> {
            if (method.getName().equals("dataVersion")) return 1L;
            Result<JSONObject> callback = (Result<JSONObject>) args[args.length - 1];
            switch (method.getName()) {
                case "leads" -> callback.success(page);
                case "lead" -> { if (parentReads.incrementAndGet() == 1) callback.success(lead); else recheck.set(callback); }
                case "leadCollection" -> {
                    relatedReads.incrementAndGet();
                    assertEquals(WorkspaceApi.LeadCollection.ACTIVITY, args[1]);
                    activities.set(callback);
                }
                default -> callback.success(new JSONObject());
            }
            return null;
        });
        SalesUi.Host host = (SalesUi.Host) Proxy.newProxyInstance(SalesUi.Host.class.getClassLoader(), new Class[]{SalesUi.Host.class}, (self, method, args) -> {
            if (method.getName().equals("workspaceApi")) return api;
            if (method.getName().equals("restore")) ((Result<JSONObject>) args[0]).success(profile);
            return method.getReturnType() == boolean.class ? false : null;
        });
        Activity activity = runner.startActivitySync(new Intent(runner.getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            runner.waitForIdleSync();
            runner.runOnMainSync(() -> new SalesUi(activity, host).start());
            runner.waitForIdleSync();
            click(activity, NAME);
            assertPresent(activity, "Lead actions", true);
            // Activity is now the initial panel. Revoke access while that first page is loading.
            assertPresent(activity, "Lead Activity", true);
            assertNotNull(activities.get());
            runner.runOnMainSync(() -> activities.get().failure(new ApiError(404, "NOT_FOUND", "Collection denied")));
            runner.waitForIdleSync();
            assertEquals(2, parentReads.get());
            assertEquals(1, relatedReads.get());
            assertNotNull(recheck.get());
            assertPresent(activity, "Lead actions", false);
            assertPresent(activity, PHONE, false);
            if (keepParent) recheck.get().success(lead);
            else recheck.get().failure(new ApiError(404, "NOT_FOUND", "Lead denied"));
            runner.waitForIdleSync();
            assertPresent(activity, "Lead actions", keepParent);
            assertPresent(activity, keepParent ? "Collection denied" : "Lead denied", true);
            assertEquals(1, relatedReads.get());
        } finally { runner.runOnMainSync(activity::finish); }
    }

    private void click(Activity activity, String name) {
        runner.runOnMainSync(() -> {
            View view = find(activity.getWindow().getDecorView(), name);
            assertNotNull(name, view);
            while (!view.isClickable() && view.getParent() instanceof View parent) view = parent;
            assertTrue(view.performClick());
        });
        runner.waitForIdleSync();
    }

    private void assertPresent(Activity activity, String name, boolean present) {
        runner.runOnMainSync(() -> assertEquals(name, present, find(activity.getWindow().getDecorView(), name) != null));
    }

    private static View find(View view, String name) {
        if (!view.isShown()) return null;
        if (name.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription())
                || view instanceof TextView text && name.contentEquals(text.getText())) return view;
        if (view instanceof ViewGroup group) {
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View child = find(group.getChildAt(i), name);
                if (child != null) return child;
            }
        }
        return null;
    }
}
