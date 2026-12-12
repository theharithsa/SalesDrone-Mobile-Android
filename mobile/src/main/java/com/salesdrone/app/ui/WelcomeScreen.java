package com.salesdrone.app.ui;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.*;

import com.salesdrone.app.R;

/** The illustration and forms share one reading order, including on a two-column window. */
final class WelcomeScreen {
    private final Widgets w;
    private boolean entered;

    WelcomeScreen(Widgets widgets) {
        w = widgets;
    }

    void reset() {
        entered = false;
    }

    void render(
            LinearLayout page,
            boolean busy,
            boolean configured,
            String error,
            String invitation,
            Runnable google,
            Runnable demo,
            Runnable review,
            Runnable accept,
            Runnable signOut,
            Runnable diagnostics) {
        boolean wide =
                w.activity.getResources().getConfiguration().screenWidthDp >= 600
                        && w.activity.getResources().getConfiguration().fontScale < 1.6f;
        LinearLayout spread = wide ? w.row() : w.column();
        spread.setGravity(Gravity.CENTER);
        w.add(page, spread, wide ? 14 : 6);

        ImageView art = new ImageView(w.activity);
        art.setImageResource(R.drawable.welcome_workspace);
        art.setAdjustViewBounds(true);
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        art.setBackground(w.surface(Color.WHITE, 22, true));
        art.setClipToOutline(true);
        art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        w.pad(art, 10, 16, 10, 16);
        spread.addView(
                art, wide ? w.grow() : new LinearLayout.LayoutParams(Widgets.MATCH, Widgets.WRAP));

        LinearLayout form = w.column();
        w.pad(form, wide ? 26 : 2, wide ? 0 : 24, 2, 0);
        spread.addView(
                form, wide ? w.grow() : new LinearLayout.LayoutParams(Widgets.MATCH, Widgets.WRAP));
        String heading = invitation != null ? "Workspace invitation" : "Welcome to SalesDrone";
        TextView title = w.heading(heading);
        title.setTextSize(wide ? 34 : 38);
        title.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        title.setLetterSpacing(-.045f);
        w.add(form, title, 0);
        w.add(
                form,
                w.text(
                        invitation == null
                                ? "Sign in with your workspace Google account."
                                : "Join the workspace as " + invitation + ".",
                        16,
                        w.muted,
                        false),
                6);
        if (!error.isEmpty()) {
            TextView status = w.text(error, 15, w.dark ? 0xffffb4ab : 0xff9d281e, false);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            w.add(form, status, 12);
        }
        if (busy) {
            LinearLayout loading = w.row();
            ProgressBar spinner = new ProgressBar(w.activity);
            spinner.setIndeterminateTintList(ColorStateList.valueOf(w.blue));
            loading.addView(spinner, w.dp(20), w.dp(20));
            TextView status = w.text("Connecting…", 15, w.muted, false);
            w.pad(status, 10, 0, 0, 0);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            loading.addView(status);
            w.add(form, loading, 22);
            return;
        }
        if (invitation != null) {
            w.add(form, w.button("Accept workspace invitation", true, accept), 20);
            w.add(form, w.button("Sign out", false, signOut), 8);
        } else {
            if (configured) {
                Button button = w.button("Continue with Google", false, google);
                w.clickable(button, Color.WHITE, 24, true, google);
                button.setTextColor(0xff1f1f1f);
                button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                var mark = w.activity.getDrawable(R.drawable.google_g).mutate();
                mark.setBounds(0, 0, w.dp(20), w.dp(20));
                button.setCompoundDrawablesRelative(mark, null, null, null);
                w.pad(button, 18, 8, 18, 8);
                w.add(form, button, 22);
            } else
                w.add(
                        form,
                        w.text(
                                "Workspace sign-in is unavailable in this build.",
                                14,
                                w.muted,
                                false),
                        14);
            Button preview = w.button("Open demo workspace", !configured, demo);
            w.add(form, preview, 10);
            TextView local =
                    w.text("Explore with fictional leads on this device.", 13, w.muted, false);
            local.setGravity(Gravity.CENTER);
            w.add(form, local, 6);
            w.add(form, w.button("Open review workspace", false, review), 14);
            w.add(form, w.text("Full admin access with local records, a simulated mailbox and offline insights.", 13, w.muted, false), 4);
        }
        Button link = w.button("Usage diagnostics", false, diagnostics);
        w.clickable(link, w.paper, 12, false, diagnostics);
        w.add(form, link, 12);
        w.add(form, w.button("Privacy & data", false, () -> PrivacyScreen.open(w)), 4);
        if (!entered && ValueAnimator.areAnimatorsEnabled()) {
            reveal(art, 0);
            reveal(form, 65);
        }
        entered = true;
    }

    private void reveal(View view, long delay) {
        view.setTranslationY(w.dp(12));
        view.setAlpha(0f);
        view.animate()
                .translationY(0)
                .alpha(1)
                .setStartDelay(delay)
                .setDuration(285)
                .setInterpolator(new PathInterpolator(.2f, 0f, 0f, 1f))
                .start();
    }
}
