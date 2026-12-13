package com.salesdrone.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import com.salesdrone.app.data.*;

import org.json.JSONObject;

import java.util.*;
import java.util.concurrent.*;

/**
 * Push payloads only wake the signed-in user's inbox. CRM content is loaded under the current
 * membership.
 */
public final class ReminderPush extends FirebaseMessagingService {
    private static final String STORE = "registered-reminders", CHANNEL = "salesdrone_reminders";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    private static android.content.SharedPreferences store(Context c) {
        return c.getSharedPreferences(STORE, MODE_PRIVATE);
    }

    private static String uid() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        return user == null ? "" : user.getUid();
    }

    static boolean enabled(Context c) {
        return c.getSystemService(NotificationManager.class).areNotificationsEnabled()
                && (Build.VERSION.SDK_INT < 33
                        || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                                == PackageManager.PERMISSION_GRANTED);
    }

    static void channel(Context c) {
        c.getSystemService(NotificationManager.class)
                .createNotificationChannel(
                        new NotificationChannel(
                                CHANNEL,
                                "SalesDrone reminders",
                                NotificationManager.IMPORTANCE_DEFAULT));
    }

    static void reviewNotification(Context context, String message) {
        if (!context.getSharedPreferences("workspace-mode", Context.MODE_PRIVATE).getBoolean("review", false)) return;
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        channel(context);
        var notice = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ui_notification).setContentTitle("SalesDrone review workspace")
                .setContentText(message).setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build();
        context.getSystemService(NotificationManager.class).notify("review", 2, notice);
    }

    static void register(Context c, SalesDroneApi api, Result<JSONObject> result) {
        String account = uid();
        if (account.isEmpty() || !enabled(c)) {
            result.failure(
                    new ApiError(
                            403,
                            "PERMISSION",
                            "Allow reminders in Android notification settings."));
            return;
        }
        android.content.SharedPreferences prefs = store(c);
        boolean existing = account.equals(prefs.getString("owner", ""));
        String id = existing ? prefs.getString("device", "") : UUID.randomUUID().toString();
        IO.execute(
                () -> {
                    try {
                        FirebaseMessaging messaging = FirebaseMessaging.getInstance();
                        if (!existing) Tasks.await(messaging.deleteToken(), 20, TimeUnit.SECONDS);
                        String token = Tasks.await(messaging.getToken(), 20, TimeUnit.SECONDS);
                        if (!account.equals(uid())) throw new IllegalStateException();
                        sendRegistration(c, api, account, id, token, result);
                    } catch (Exception ex) {
                        c.getMainExecutor()
                                .execute(
                                        () ->
                                                result.failure(
                                                        new ApiError(
                                                                0,
                                                                "PUSH",
                                                                "Device registration failed. Check"
                                                                    + " the connection and try"
                                                                    + " again.")));
                    }
                });
    }

    private static void sendRegistration(
            Context c,
            SalesDroneApi api,
            String account,
            String id,
            String token,
            Result<JSONObject> result)
            throws org.json.JSONException {
        JSONObject body =
                new JSONObject()
                        .put("id", id)
                        .put("token", token)
                        .put("label", "SalesDrone Android · " + Build.MODEL);
        api.workspaceRequest(
                WorkspaceTool.DEVICES,
                "POST",
                "/devices",
                body,
                null,
                new Result<>() {
                    public void success(JSONObject data) {
                        if (!account.equals(uid())) {
                            result.failure(
                                    new ApiError(
                                            401,
                                            "SESSION_CHANGED",
                                            "The signed-in account changed."));
                            return;
                        }
                        store(c).edit().putString("owner", account).putString("device", id).apply();
                        channel(c);
                        result.success(data);
                    }

                    public void failure(ApiError e) {
                        result.failure(e);
                    }
                });
    }

    static void revoke(Context c, SalesDroneApi api, String id, Result<JSONObject> result) {
        api.workspaceRequest(
                WorkspaceTool.DEVICES,
                "DELETE",
                "/devices/" + id,
                null,
                null,
                new Result<>() {
                    public void success(JSONObject data) {
                        if (id.equals(store(c).getString("device", ""))) forget(c);
                        result.success(data);
                    }

                    public void failure(ApiError e) {
                        result.failure(e);
                    }
                });
    }

    static void forget(Context c) {
        store(c).edit().clear().apply();
        c.getSystemService(NotificationManager.class).cancelAll();
    }

    @Override
    public void onNewToken(String token) {
        super.onNewToken(token);
        String owner = store(this).getString("owner", "");
        if (owner.isEmpty() || !owner.equals(uid()) || !enabled(this)) return;
        String id = store(this).getString("device", "");
        SalesDroneApi api = ((SalesDroneApplication) getApplication()).liveSession().api();
        try {
            sendRegistration(
                    this,
                    api,
                    owner,
                    id,
                    token,
                    new Result<>() {
                        public void success(JSONObject ignored) {}

                        public void failure(ApiError ignored) {}
                    });
        } catch (org.json.JSONException ignored) {
        }
    }

    @Override
    public void onMessageReceived(RemoteMessage message) {
        super.onMessageReceived(message);
        String owner = store(this).getString("owner", "");
        if (owner.isEmpty()
                || !owner.equals(uid())
                || !enabled(this)
                || !message.getData().containsKey("deliveryId")) return;
        ((SalesDroneApplication) getApplication()).liveSession().api().invalidateReads();
        channel(this);
        Intent open =
                new Intent(this, MainActivity.class)
                        .setAction("com.salesdrone.app.OPEN_INBOX")
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap =
                PendingIntent.getActivity(
                        this,
                        0,
                        open,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n =
                new Notification.Builder(this, CHANNEL)
                        .setSmallIcon(R.drawable.ui_notification)
                        .setContentTitle("SalesDrone reminder")
                        .setContentText("Open your workspace inbox.")
                        .setAutoCancel(true)
                        .setVisibility(Notification.VISIBILITY_PRIVATE)
                        .setContentIntent(tap)
                        .build();
        getSystemService(NotificationManager.class)
                .notify(message.getData().get("deliveryId"), 1, n);
    }
}
