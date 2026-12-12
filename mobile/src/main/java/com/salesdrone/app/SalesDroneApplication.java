package com.salesdrone.app;

import android.app.Application;
import android.content.SharedPreferences;
import com.salesdrone.app.data.LiveSession;
import com.salesdrone.app.data.ReviewSession;
import com.salesdrone.app.telemetry.ProductAnalytics;
import com.salesdrone.app.telemetry.Telemetry;

/** Restores the rep's identity before the first screen and follows Firebase for this process. */
public final class SalesDroneApplication extends Application {
    private LiveSession live;
    private ReviewSession review;

    @Override
    public void onCreate() {
        super.onCreate();
        if (!getPackageName().equals(Application.getProcessName()))
            return;
        live = new LiveSession(this);
        review = new ReviewSession(this, message -> ReminderPush.reviewNotification(this, message));
        SharedPreferences workspace = getSharedPreferences("workspace-mode", MODE_PRIVATE);
        ProductAnalytics.reviewWorkspace(review.active());
        ProductAnalytics.initialize(this);
        Telemetry.initialize(this, workspace.getBoolean("demo", false) || review.active() ? null : live.signedInEmail());
        live.observeEmail(
                email -> Telemetry.identity(this, workspace.getBoolean("demo", false) || review.active() ? null : email));
    }

    LiveSession liveSession() {
        return live;
    }
    ReviewSession reviewSession() { return review; }
}
