package com.salesdrone.app;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class WorkspaceScreenTest {
    private final Instrumentation runner = InstrumentationRegistry.getInstrumentation();
    private final UiDevice device = UiDevice.getInstance(runner);
    private final Context context = runner.getTargetContext();
    private final SharedPreferences mode =
            context.getSharedPreferences("workspace-mode", Context.MODE_PRIVATE);
    private boolean previousDemo;
    private boolean hadPreference;
    private Activity screen;

    @Before
    public void enterDemo() throws Exception {
        device.wakeUp();
        device.executeShellCommand("wm dismiss-keyguard");
        device.waitForIdle();
        hadPreference = mode.contains("demo");
        previousDemo = mode.getBoolean("demo", false);
        mode.edit().putBoolean("demo", true).commit();
    }

    private void open(String tool) {
        screen =
                runner.startActivitySync(
                        new Intent(context, WorkspaceToolActivity.class)
                                .putExtra("tool", tool)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private String foreground() {
        return "Expected SalesDrone in foreground. Active package: " + device.getCurrentPackageName();
    }

    @After
    public void restoreWorkspace() {
        if (screen != null) runner.runOnMainSync(screen::finish);
        SharedPreferences.Editor edit = mode.edit();
        if (hadPreference) edit.putBoolean("demo", previousDemo);
        else edit.remove("demo");
        edit.commit();
    }

    @Test
    public void leadActionsAreAlignedAndModalBackKeepsTheLead() {
        screen = runner.startActivitySync(new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        String pkg = context.getPackageName();
        UiObject2 leads = device.wait(Until.findObject(By.res(pkg, "nav_leads")), 15000);
        assertNotNull(foreground(), leads);
        device.waitForIdle();
        android.graphics.Rect first = null;
        for (String id : new String[] {"today", "leads", "emails", "tasks", "settings"}) {
            UiObject2 button = device.findObject(By.res(pkg, "nav_" + id));
            assertNotNull(id, button);
            assertNotNull(button.getContentDescription());
            assertTrue(android.text.TextUtils.isEmpty(button.getText()));
            android.graphics.Rect bounds = button.getVisibleBounds();
            if (first == null) first = bounds;
            assertTrue(Math.abs(bounds.width() - first.width()) <= 1);
            assertTrue(Math.abs(bounds.height() - first.height()) <= 1);
        }
        leads.click();
        UiObject2 lead = device.wait(Until.findObject(By.text("Anika Rao")), 10000);
        assertNotNull(lead);
        lead.click();
        assertTrue(device.wait(Until.hasObject(By.desc("Lead Activity").selected(true)), 8000));
        device.waitForIdle();
        first = null;
        for (String title : new String[] {"Call", "Email", "Note", "Task"}) {
            UiObject2 action = device.findObject(By.desc(title));
            assertNotNull(title, action);
            android.graphics.Rect bounds = action.getVisibleBounds();
            if (first == null) first = bounds;
            assertTrue(Math.abs(bounds.width() - first.width()) <= 1);
            assertEquals(first.height(), bounds.height());
        }
        device.findObject(By.desc("Note")).click();
        assertTrue(device.wait(Until.hasObject(By.desc("Save note")), 5000));
        device.pressBack();
        assertTrue(device.wait(Until.hasObject(By.desc("Lead Activity").selected(true)), 5000));
        assertTrue(device.hasObject(By.text("Anika Rao")));
        assertFalse(device.hasObject(By.clazz("android.webkit.WebView")));
    }

    @Test
    public void worksheetLoadsPartialFieldConfigurationAndBackClosesTheFilter() {
        open("worksheet");
        assertTrue(foreground(), device.wait(Until.hasObject(By.text("Lead worksheet")), 15000));
        UiObject2 filters = device.findObject(By.desc("Filter leads"));
        if (filters == null) filters = device.findObject(By.text("Filter leads"));
        assertNotNull(filters);
        filters.click();
        assertTrue(device.wait(Until.hasObject(By.text("Search in")), 5000));
        device.pressBack();
        assertTrue(device.wait(Until.gone(By.text("Search in")), 5000));
        assertTrue(device.hasObject(By.text("Lead worksheet")));
    }

    @Test
    public void demoImportOffersTheLocalWorkbookPicker() {
        open("imports");
        UiObject2 choose = device.wait(Until.findObject(By.text("Choose a workbook")), 15000);
        assertNotNull(foreground(), choose);
        assertTrue(choose.isEnabled());
        choose.click();
        assertTrue(device.wait(Until.gone(By.text("Imports & history")), 5000));
        device.pressBack();
        assertTrue(device.wait(Until.hasObject(By.text("Imports & history")), 7000));
    }

    @Test
    public void lightAndDarkWorkspaceUseNativeControlsAndThemeBackgrounds() {
        for (boolean dark : new boolean[] {false, true}) {
            screen =
                    runner.startActivitySync(
                            new Intent(context, WorkspaceToolActivity.class)
                                    .putExtra("tool", "worksheet")
                                    .putExtra("dark", dark)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            assertTrue(foreground(), device.wait(Until.hasObject(By.text("Filter leads")), 12000));
            assertTrue(
                    device.hasObject(By.clazz(android.widget.Button.class).text("Filter leads")));
            assertFalse(device.hasObject(By.clazz("android.webkit.WebView")));
            runner.runOnMainSync(
                    () -> {
                        android.view.ViewGroup content = screen.findViewById(android.R.id.content);
                        android.graphics.drawable.ColorDrawable surface =
                                (android.graphics.drawable.ColorDrawable)
                                        content.getChildAt(0).getBackground();
                        assertEquals(
                                dark ? 0xff11151d : android.graphics.Color.WHITE,
                                surface.getColor());
                        screen.finish();
                    });
            runner.waitForIdleSync();
        }
    }
}
