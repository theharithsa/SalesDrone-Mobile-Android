package com.salesdrone.app;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;

import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.GoogleAuthProvider;
import com.salesdrone.app.data.LiveSession;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

/**
 * Optional real Firebase identity test. Use a throwaway checkout and the Firebase Auth emulator.
 * <ol>
 *   <li>Start the Firebase CLI with {@code emulators:start --only auth --project demo-salesdrone-auth}.
 *       Set the auth listener to {@code 127.0.0.1:9199} in its local firebase.json.</li>
 *   <li>In the checkout only, set the mobile applicationId to {@code com.salesdrone.app.authqa}.
 *       Supply a synthetic google-services.json for that package and project, with a numeric
 *       sender ID, a matching Android app ID, a dummy API key starting with AIza (39 characters
 *       total), and a type-3 OAuth client. Use no production credentials. In this test APK only,
 *       permit cleartext for the single domain {@code 127.0.0.1} via a network-security-config.</li>
 *   <li>Build {@code :mobile:assembleCrmDebug :mobile:assembleCrmDebugAndroidTest}. Install both
 *       APKs on the test AVD and run {@code adb reverse tcp:9199 tcp:9199}.</li>
 *   <li>Run {@code adb shell am instrument -w -e authEmulatorPort 9199 -e class
 *       com.salesdrone.app.LiveIdentityEmulatorTest#signInEmulatedGoogleAccount
 *       com.salesdrone.app.authqa.test/androidx.test.runner.AndroidJUnitRunner} on a fresh
 *       installation. Run {@code adb shell am force-stop com.salesdrone.app.authqa}, then run
 *       the same instrumentation command for {@code restoredGoogleAccountAndSignOutNotifyObserver}.</li>
 * </ol>
 * The default test suite skips both cases. They require the emulator argument, and reject any
 * project other than the demo project before performing sign-in.
 * Add {@code -e verifyGooglePhoto true} to both commands to also fetch Google's public default
 * profile image. Without this option the two tests work entirely against the local emulator.
 */
public class LiveIdentityEmulatorTest {
    private static final String EMAIL = "android-firebase-auth-qa@example.invalid";
    private LiveSession session;
    private FirebaseAuth auth;

    @Before public void requireIsolatedEmulatorBuild() {
        String port = InstrumentationRegistry.getArguments().getString("authEmulatorPort");
        assumeNotNull(port);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext();
        FirebaseApp app = FirebaseApp.getInstance();
        assertEquals("Only the local test project may run identity-emulator tests",
                "demo-salesdrone-auth", app.getOptions().getProjectId());
        auth = FirebaseAuth.getInstance(app);
        auth.useEmulator("127.0.0.1", Integer.parseInt(port));
        session = ((SalesDroneApplication) context).liveSession();
    }

    @Test public void signInEmulatedGoogleAccount() throws Exception {
        assertNull(session.signedInEmail());
        CountDownLatch signedIn = new CountDownLatch(1);
        Runnable unsubscribe = session.observeEmail(email -> {
            if (EMAIL.equals(email)) signedIn.countDown();
        });
        try {
            String claims = new JSONObject().put("sub", "android-firebase-auth-qa")
                    .put("email", EMAIL).put("email_verified", true)
                    .put("picture", "https://lh3.googleusercontent.com/a/default-user=s96-c").toString();
            Tasks.await(auth.signInWithCredential(GoogleAuthProvider.getCredential(claims, null)),
                    15, TimeUnit.SECONDS);
            assertTrue(signedIn.await(5, TimeUnit.SECONDS));
            assertEquals(EMAIL, session.signedInEmail());
            assertTrue(auth.getCurrentUser().getProviderData().stream()
                    .anyMatch(provider -> "google.com".equals(provider.getProviderId())));
            verifyGooglePhoto();
            // Exercise a normal Activity stop so pending encrypted Firebase preferences reach disk
            // before the instrumentation runner terminates this process.
            Instrumentation runner = InstrumentationRegistry.getInstrumentation();
            Intent open = new Intent(runner.getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            Activity screen = runner.startActivitySync(open);
            runner.runOnMainSync(screen::finish);
            runner.waitForIdleSync();
        } finally {
            unsubscribe.run();
        }
    }

    @Test public void restoredGoogleAccountAndSignOutNotifyObserver() throws Exception {
        assertEquals("Run the sign-in test first, then restart the app process.", EMAIL, session.signedInEmail());
        CountDownLatch restored = new CountDownLatch(1);
        CountDownLatch signedOut = new CountDownLatch(1);
        Runnable unsubscribe = session.observeEmail(email -> {
            if (EMAIL.equals(email)) restored.countDown();
            if (email == null) signedOut.countDown();
        });
        try {
            assertTrue(restored.await(5, TimeUnit.SECONDS));
            verifyGooglePhoto();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(session::signOut);
            assertTrue(signedOut.await(5, TimeUnit.SECONDS));
            assertNull(session.signedInEmail());
        } finally {
            unsubscribe.run();
        }
    }

    private void verifyGooglePhoto() throws Exception {
        if (!"true".equals(InstrumentationRegistry.getArguments().getString("verifyGooglePhoto"))) return;
        // No photoURL from /me here, so the Google provider must supply the URL.
        JSONObject identity = new JSONObject().put("uid", auth.getCurrentUser().getUid());
        CountDownLatch arrived = new CountDownLatch(1);
        AtomicReference<Bitmap> image = new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() ->
                session.loadProfilePhoto(identity, bitmap -> {
                    image.set(bitmap);
                    arrived.countDown();
                }));
        assertTrue("Google photo did not arrive", arrived.await(18, TimeUnit.SECONDS));
        assertTrue(image.get().getWidth() > 0 && image.get().getWidth() <= 256);
    }
}
