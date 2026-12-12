package com.salesdrone.app;

import android.content.Context;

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

import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

/** Run both methods in separate instrumentation processes against a local demo Firebase project. */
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
                    .put("email", EMAIL).put("email_verified", true).toString();
            Tasks.await(auth.signInWithCredential(GoogleAuthProvider.getCredential(claims, null)),
                    15, TimeUnit.SECONDS);
            assertTrue(signedIn.await(5, TimeUnit.SECONDS));
            assertEquals(EMAIL, session.signedInEmail());
            assertTrue(auth.getCurrentUser().getProviderData().stream()
                    .anyMatch(provider -> "google.com".equals(provider.getProviderId())));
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
            InstrumentationRegistry.getInstrumentation().runOnMainSync(session::signOut);
            assertTrue(signedOut.await(5, TimeUnit.SECONDS));
            assertNull(session.signedInEmail());
        } finally {
            unsubscribe.run();
        }
    }
}
