package com.salesdrone.app.ui;

import static org.junit.Assert.*;

import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.view.View;
import android.widget.ImageView;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.Until;
import com.salesdrone.app.MainActivity;
import com.salesdrone.app.data.LeadIcons;
import java.util.HashSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public class LeadAvatarTest {
    private final Instrumentation runner = InstrumentationRegistry.getInstrumentation();

    @Test public void sameFixtureIdsResolveOnAllPlatforms() {
        assertEquals(16, LeadIcons.resolve("anika", null));
        assertEquals(4, LeadIcons.resolve("ravi", ""));
        assertEquals(2, LeadIcons.resolve("polygenelubricants", null));
        assertEquals(17, LeadIcons.resolve("ड्रोन", "future-value"));
        assertEquals(12, LeadIcons.resolve("🌿A", null));
        assertEquals(-1, LeadIcons.resolve("", "sd-01"));
        assertEquals(-1, LeadIcons.resolve(null, null));
        assertEquals(0, LeadIcons.resolve("anika", "sd-01"));
        assertEquals(24, LeadIcons.resolve("anika", "sd-25"));
        for (String invalid : new String[]{"SD-01", "sd-00", "sd-26", "sd-1", "sd- 1", "https://example.test"})
            assertEquals(-1, LeadIcons.indexOf(invalid));
    }

    @Test public void allCatalogEntriesHaveDistinctLabelsAndStableKeys() {
        LeadIcons catalog = LeadIcons.get(runner.getTargetContext());
        var labels = new HashSet<String>();
        for (int i = 0; i < 25; i++) {
            assertEquals(i, LeadIcons.indexOf(catalog.id(i)));
            assertTrue(labels.add(catalog.label(i)));
        }
    }

    @Test public void rowsAndReadOnlyHeadersStayDecorativeInBothThemes() {
        var activity = runner.startActivitySync(new Intent(runner.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            runner.runOnMainSync(() -> {
                Widgets w = new Widgets(activity);
                for (boolean dark : new boolean[]{false, true}) {
                    w.theme(dark);
                    var line = w.row();
                    w.avatars.addTo(line, "", "sd-02", 44);
                    assertEquals(0, line.getChildCount());
                    for (int dp : new int[]{40, 44, 60}) {
                        line.removeAllViews();
                        if (dp == 60) w.avatars.addToHeader(line, "anika", "sd-01", "Anika Rao", dp, null);
                        else w.avatars.addTo(line, "anika", "sd-01", dp);
                        ImageView avatar = (ImageView) line.getChildAt(0);
                        assertEquals(w.dp(dp), avatar.getLayoutParams().width);
                        assertEquals(w.dp(dp), avatar.getLayoutParams().height);
                        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, avatar.getImportantForAccessibility());
                        assertFalse(avatar.isClickable());
                        assertNotNull(avatar.getDrawable());
                        assertNull(avatar.getColorFilter());
                    }
                }
            });
        } finally {
            runner.runOnMainSync(activity::finish);
        }
    }

    @Test public void pickerReturnsStableKeyAndNullForReset() throws Exception {
        var activity = runner.startActivitySync(new Intent(runner.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        var device = UiDevice.getInstance(runner);
        var saved = new AtomicReference<>("sd-03");
        var applied = new CountDownLatch(1);
        var cleared = new CountDownLatch(1);
        var host = new AtomicReference<Dialog>();
        try {
            runner.waitForIdleSync();
            runner.runOnMainSync(() -> {
                Widgets w = new Widgets(activity);
                w.theme(false);
                var header = w.row();
                w.avatars.addToHeader(header, "anika", "sd-03", "Anika Rao", 81, id -> {
                    saved.set(id);
                    if (id == null) cleared.countDown();
                    else applied.countDown();
                });
                // Keep the fixture independent of the activity's asynchronous workspace restore.
                host.set(new Dialog(activity));
                host.get().setContentView(header);
                host.get().show();
                header.getChildAt(0).performClick();
            });
            var option = device.wait(Until.findObject(By.desc("Teal shirt, 2 of 25")), 5000);
            assertNotNull(option);
            assertTrue(device.hasObject(By.text("Anika Rao")));
            assertTrue(device.findObject(By.desc("Rose sweater, 3 of 25")).isSelected());
            device.waitForIdle();
            option.click();
            assertTrue("Pick callback", applied.await(5, TimeUnit.SECONDS));
            assertTrue(device.wait(Until.gone(By.desc("Teal shirt, 2 of 25")), 4000));
            assertEquals("sd-02", saved.get());
            device.findObject(By.desc("Change lead avatar")).click();
            var reset = device.wait(Until.findObject(By.text(java.util.regex.Pattern.compile("(?i)use default"))), 5000);
            assertNotNull(reset);
            reset.click();
            assertTrue("Reset callback", cleared.await(5, TimeUnit.SECONDS));
            assertTrue(device.wait(Until.gone(By.desc("Teal shirt, 2 of 25")), 4000));
            assertNull(saved.get());
        } finally {
            runner.runOnMainSync(() -> {
                if (host.get() != null) host.get().dismiss();
                activity.finish();
            });
        }
    }
}
