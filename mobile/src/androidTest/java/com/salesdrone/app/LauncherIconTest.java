package com.salesdrone.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

public class LauncherIconTest {
    @Test public void launcherAndShareTargetUseTheAdaptiveProductMark() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        PackageManager packages = app.getPackageManager();
        Intent launch = packages.getLaunchIntentForPackage(app.getPackageName());
        assertNotNull(launch);
        Drawable icon = packages.getActivityIcon(launch);
        assertTrue(icon instanceof AdaptiveIconDrawable);
        AdaptiveIconDrawable adaptive = (AdaptiveIconDrawable) icon;
        assertNotNull(adaptive.getBackground());
        assertNotNull(adaptive.getForeground());
        if (Build.VERSION.SDK_INT >= 33) assertNotNull(adaptive.getMonochrome());
        Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(app.getPackageName());
        assertEquals(launch.getComponent(), share.resolveActivity(packages));
        assertTrue(packages.getActivityIcon(share) instanceof AdaptiveIconDrawable);
    }
}
