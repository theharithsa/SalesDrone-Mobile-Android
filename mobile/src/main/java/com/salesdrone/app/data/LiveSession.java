package com.salesdrone.app.data;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.CancellationSignal;

import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.ClearCredentialException;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.NoCredentialException;

import com.google.android.gms.tasks.Tasks;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;
import com.google.firebase.auth.UserInfo;

import com.salesdrone.app.telemetry.Telemetry;

import org.json.JSONObject;

import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Firebase identity, Play Integrity attestation and verified SalesDrone membership. */
public final class LiveSession {
    private static final AtomicLong GENERATION = new AtomicLong();
    private static final ExecutorService PHOTOS = Executors.newSingleThreadExecutor();
    private final Context context;
    private final String projectId;
    private final String webClientId;
    private final FirebaseAuth auth;
    private final FirebaseAppCheck check;
    private SalesDroneApi client;

    public LiveSession(Context context) {
        this.context = context.getApplicationContext();
        FirebaseApp firebase = FirebaseApp.initializeApp(this.context);
        String client = null;
        if (firebase != null) {
            int id = context.getResources().getIdentifier("default_web_client_id", "string", context.getPackageName());
            if (id != 0) client = context.getString(id);
        }
        this.projectId = firebase == null ? null : firebase.getOptions().getProjectId();
        this.webClientId = client;
        if (firebase != null && projectId != null && webClientId != null && !webClientId.isEmpty()) {
            this.check = FirebaseAppCheck.getInstance(firebase);
            check.installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance());
            this.auth = FirebaseAuth.getInstance(firebase);
        } else {
            this.check = null;
            this.auth = null;
        }
    }

    public boolean configured() { return auth != null; }
    public boolean hasUser() { return configured() && auth.getCurrentUser() != null; }

    public String signedInEmail() {
        FirebaseUser user = configured() ? auth.getCurrentUser() : null;
        return user == null ? null : user.getEmail();
    }

    public void loadProfilePhoto(JSONObject identity, Consumer<Bitmap> display) {
        FirebaseUser user = configured() ? auth.getCurrentUser() : null;
        if (user == null || identity == null || !user.getUid().equals(identity.optString("uid"))) return;
        URL photo = GoogleProfilePhoto.trusted(identity.optString("photoURL"));
        if (photo == null) {
            for (UserInfo provider : user.getProviderData()) {
                if (GoogleAuthProvider.PROVIDER_ID.equals(provider.getProviderId())) {
                    photo = GoogleProfilePhoto.trusted(String.valueOf(provider.getPhotoUrl()));
                    break;
                }
            }
        }
        if (photo == null) photo = GoogleProfilePhoto.trusted(String.valueOf(user.getPhotoUrl()));
        if (photo == null) return;
        URL source = photo;
        long generation = GENERATION.get();
        PHOTOS.execute(() -> {
            Bitmap bitmap = GoogleProfilePhoto.fetch(source);
            if (bitmap == null) return;
            context.getMainExecutor().execute(() -> {
                FirebaseUser current = auth.getCurrentUser();
                if (generation == GENERATION.get() && current != null && user.getUid().equals(current.getUid()))
                    display.accept(bitmap);
            });
        });
    }

    public Runnable observeEmail(Consumer<String> observer) {
        if (!configured()) {
            observer.accept(null);
            return () -> {};
        }
        FirebaseAuth.AuthStateListener listener = source -> {
            FirebaseUser user = source.getCurrentUser();
            synchronized (LiveSession.this) {
                if (client != null && !client.isCurrent()) forgetClient();
            }
            observer.accept(user == null ? null : user.getEmail());
        };
        auth.addAuthStateListener(listener);
        return () -> auth.removeAuthStateListener(listener);
    }

    public void restore(Result<JSONObject> result) {
        if (!configured()) { result.success(null); return; }
        long epoch = GENERATION.get();
        auth.addAuthStateListener(new FirebaseAuth.AuthStateListener() {
            @Override public void onAuthStateChanged(FirebaseAuth source) {
                source.removeAuthStateListener(this);
                if (epoch != GENERATION.get()) { result.failure(changed()); return; }
                FirebaseUser user = source.getCurrentUser();
                if (user == null) result.success(null);
                else loadProfile(user.getUid(), result);
            }
        });
    }

    public void signIn(Activity activity, Result<JSONObject> result) {
        if (!configured()) {
            result.failure(new ApiError(0, "SIGN_IN_CONFIG", "This build needs the Android Firebase configuration to sign in."));
            return;
        }
        if (pendingCredential != null || exchanging) {
            result.failure(new ApiError(0, "SIGN_IN_PENDING", "Finish the current sign-in before starting another."));
            return;
        }
        long epoch = GENERATION.incrementAndGet();
        forgetClient();
        CancellationSignal signal = new CancellationSignal();
        pendingCredential = signal;
        Telemetry.Login login = Telemetry.beginLogin();
        Result<JSONObject> attempt = new Result<>() {
            @Override public void success(JSONObject profile) { result.success(profile); }
            @Override public void failure(ApiError error) { login.failed(); result.failure(error); }
        };
        GetSignInWithGoogleOption option = new GetSignInWithGoogleOption.Builder(webClientId).build();
        GetCredentialRequest request = new GetCredentialRequest.Builder().addCredentialOption(option).build();
        CredentialManager.create(context).getCredentialAsync(activity, request, signal,
                context.getMainExecutor(), new CredentialManagerCallback<>() {
                    @Override public void onResult(GetCredentialResponse response) {
                        if (pendingCredential == signal) pendingCredential = null;
                        if (epoch != GENERATION.get() || activity.isDestroyed()) { attempt.failure(changed()); return; }
                        Credential credential = response.getCredential();
                        if (!(credential instanceof CustomCredential) ||
                                !GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
                            attempt.failure(new ApiError(401, "GOOGLE_CREDENTIAL", "Google returned an unsupported credential."));
                            return;
                        }
                        String idToken;
                        try {
                            idToken = GoogleIdTokenCredential.createFrom(credential.getData()).getIdToken();
                        } catch (Exception e) {
                            attempt.failure(new ApiError(401, "GOOGLE_CREDENTIAL", "Google sign-in could not read the selected account."));
                            return;
                        }
                        exchanging = true;
                        auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null))
                                .addOnCompleteListener(context.getMainExecutor(), task -> {
                                    exchanging = false;
                                    if (epoch != GENERATION.get()) {
                                        // A sign-out completed while Firebase was persisting this account.
                                        auth.signOut();
                                        attempt.failure(changed());
                                        return;
                                    }
                                    if (!task.isSuccessful() || task.getResult().getUser() == null) {
                                        attempt.failure(new ApiError(401, "AUTHENTICATION_FAILED", "Google sign-in could not be completed. Check your connection or try again."));
                                        return;
                                    }
                                    login.succeeded(signedInEmail());
                                    loadProfile(task.getResult().getUser().getUid(), result);
                                });
                    }

                    @Override public void onError(GetCredentialException e) {
                        if (pendingCredential == signal) pendingCredential = null;
                        if (epoch != GENERATION.get()) { attempt.failure(changed()); return; }
                        if (e instanceof GetCredentialCancellationException) {
                            attempt.failure(new ApiError(0, "CANCELLED", "Sign-in was cancelled."));
                        } else if (e instanceof NoCredentialException) {
                            attempt.failure(new ApiError(0, "NO_GOOGLE_ACCOUNT", "Add a Google account to this device, then sign in again."));
                        } else {
                            attempt.failure(new ApiError(0, "GOOGLE_SIGN_IN", "Google sign-in is unavailable. Check Google Play services and the app’s signing certificate."));
                        }
                    }
                });
    }

    // User actions and Firebase/Credential Manager callbacks are serialized on the main thread.
    private static CancellationSignal pendingCredential;
    private static boolean exchanging;

    public void signOut() {
        GENERATION.incrementAndGet();
        forgetClient();
        if (pendingCredential != null) {
            pendingCredential.cancel();
            pendingCredential = null;
        }
        if (!configured()) return;
        auth.signOut();
        CredentialManager.create(context).clearCredentialStateAsync(new ClearCredentialStateRequest(),
                null, context.getMainExecutor(), new CredentialManagerCallback<>() {
                    @Override public void onResult(Void ignored) { }
                    @Override public void onError(ClearCredentialException ignored) { }
                });
    }

    private void loadProfile(String uid, Result<JSONObject> result) {
        SalesDroneApi bound = api();
        bound.profile(new Result<>() {
            @Override public void success(JSONObject profile) {
                JSONObject identity = profile.optJSONObject("identity");
                if (identity == null || !uid.equals(identity.optString("uid")) || !bound.isCurrent()) {
                    bound.revoke();
                    result.failure(changed());
                } else {
                    bound.verified(profile);
                    result.success(profile);
                }
            }

            @Override public void failure(ApiError error) { result.failure(error); }
        });
    }

    public void acceptInvitation(String id, Result<JSONObject> result) {
        FirebaseUser user = configured() ? auth.getCurrentUser() : null;
        if (user == null) { result.failure(changed()); return; }
        String uid = user.getUid();
        api().acceptInvitation(id, new Result<>() {
            @Override public void success(JSONObject value) { loadProfile(uid, result); }
            @Override public void failure(ApiError error) { result.failure(error); }
        });
    }

    private synchronized void forgetClient() {
        if (client != null) client.revoke();
        client = null;
    }

    public synchronized SalesDroneApi api() {
        if (client != null && client.isCurrent()) return client;
        forgetClient();
        long epoch = GENERATION.get();
        FirebaseUser user = configured() ? auth.getCurrentUser() : null;
        String uid = user == null ? null : user.getUid();
        client = new SalesDroneApi(configured() ? projectId : "unconfigured", new SalesDroneApi.Authorization() {
            @Override public boolean current() {
                FirebaseUser current = configured() ? auth.getCurrentUser() : null;
                return current != null && current.getUid().equals(uid) && GENERATION.get() == epoch;
            }

            @Override public String[] tokens(boolean refresh) throws ApiError {
                if (!current()) throw changed();
                String idToken;
                try {
                    idToken = Tasks.await(user.getIdToken(refresh), 30, TimeUnit.SECONDS).getToken();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw changed();
                } catch (Exception e) {
                    throw new ApiError(401, "ID_TOKEN", "Your Google session could not be verified. Try signing in again.");
                }
                if (idToken == null || !current()) throw changed();
                try {
                    String proof = Tasks.await(check.getAppCheckToken(refresh), 30, TimeUnit.SECONDS).getToken();
                    return new String[]{idToken, proof};
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw changed();
                } catch (Exception e) {
                    throw new ApiError(403, "APP_CHECK", "Device verification failed. Use a registered build on a supported Android device.");
                }
            }
        });
        return client;
    }

    static ApiError changed() {
        return new ApiError(401, "SESSION_CHANGED", "Your sign-in session changed. Reopen the workspace.");
    }
}
