package com.salesdrone.app.ui;

import android.animation.ValueAnimator;
import android.view.Gravity;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.salesdrone.app.R;
import java.util.function.IntConsumer;

/** Persistent screen chrome. Only a destination change replaces the scrolling page. */
final class NativeShell {
    enum Motion { SAME, REPLACE, ENTER, TAB, FORWARD, BACK }
    private static final int MATCH = Widgets.MATCH, WRAP = Widgets.WRAP;
    private static final PathInterpolator ENTER = new PathInterpolator(.2f, 0f, 0f, 1f);

    private final Widgets w;
    private final IntConsumer select;
    private LinearLayout root, page, header;
    private FrameLayout viewport;
    private ScrollView outgoing;
    private NavigationDock navigation;
    private boolean rail, navigationDark, showNavigation;
    private int navigationAccent;
    LinearLayout body;
    ScrollView scroll;

    NativeShell(Widgets widgets, IntConsumer select) {
        w = widgets;
        this.select = select;
    }

    private void createFrame() {
        root = w.row();
        root.setFocusableInTouchMode(true);
        page = w.column();
        root.addView(page, new LinearLayout.LayoutParams(0, MATCH, 1));
        header = w.row();
        w.pad(header, 16, 2, 16, 2);
        header.setMinimumHeight(w.dp(54));
        page.addView(header, MATCH, WRAP);
        viewport = new FrameLayout(w.activity);
        page.addView(viewport, new LinearLayout.LayoutParams(MATCH, 0, 1));
        w.activity.setContentView(root);
        root.getViewTreeObserver().addOnGlobalLayoutListener(this::updateNavigationVisibility);
    }

    void begin(Motion motion, String previous, AccountAvatar avatar, Runnable back, Runnable workspace) {
        if (root == null) createFrame();
        root.setBackgroundColor(w.paper);
        header.setVisibility(previous == null && avatar == null ? View.GONE : View.VISIBLE);
        setHeader(previous, avatar, back, workspace);
        if (motion != Motion.SAME || scroll == null) {
            replacePage(motion);
        } else {
            body.removeAllViews();
        }
        scroll.setBackgroundColor(w.paper);
    }

    private void setHeader(String previous, AccountAvatar avatar, Runnable back, Runnable workspace) {
        header.removeAllViews();
        if (header.getVisibility() == View.GONE) return;
        LinearLayout name = w.row();
        if (previous == null) {
            ImageView mark = new ImageView(w.activity);
            mark.setImageResource(R.drawable.ui_mark);
            if (w.dark) mark.setColorFilter(w.ink);
            name.addView(mark, w.dp(30), w.dp(30));
            TextView brand = w.text("SalesDrone", 17, w.ink, true);
            w.pad(brand, 8, 0, 0, 0);
            name.addView(brand);
            name.setMinimumHeight(w.dp(48));
        } else {
            name.addView(w.icon(R.drawable.ui_back, w.ink), w.dp(22), w.dp(22));
            TextView text = w.text(previous, 16, w.ink, true);
            w.pad(text, 6, 0, 0, 0);
            name.addView(text);
            name.setMinimumHeight(w.dp(48));
            name.setContentDescription("Back to " + previous);
            w.clickable(name, w.paper, 12, false, back);
        }
        header.addView(name, w.grow());
        if (avatar != null) {
            FrameLayout profile = avatar.view(w, 48);
            profile.setContentDescription("Open workspace");
            w.clickable(profile, w.pale, 24, false, workspace);
            header.addView(profile, w.dp(48), w.dp(48));
        }
    }

    void todayHeader(Runnable tools, Runnable inbox) {
        var name = (LinearLayout) header.getChildAt(0);
        name.addView(w.icon(R.drawable.sd_down, w.muted), w.dp(20), w.dp(20));
        w.clickable(name, w.paper, 16, false, tools);
        name.setContentDescription("Workspace tools");
        if (inbox != null) header.addView(w.iconButton(R.drawable.sd_bell, "Notifications", w.ink, false, inbox),
                1, new LinearLayout.LayoutParams(w.dp(48), w.dp(48)));
    }

    void headerAction(int image, String label, Runnable press) {
        header.addView(w.iconButton(image, label, w.ink, true, press), w.dp(48), w.dp(48));
    }

    private void replacePage(Motion motion) {
        if (outgoing != null) {
            outgoing.animate().cancel();
            viewport.getOverlay().remove(outgoing);
            outgoing = null;
        }
        ScrollView old = scroll;
        boolean animate = old != null && old.isLaidOut() && viewport.isShown()
                && motion != Motion.REPLACE && ValueAnimator.areAnimatorsEnabled();
        if (old != null) {
            old.animate().cancel();
            if (old.hasFocus()) root.requestFocus();
            if (animate) {
                // The old page is drawn briefly but cannot receive input or accessibility focus.
                viewport.getOverlay().add(old);
                outgoing = old;
            } else {
                viewport.removeView(old);
            }
        }
        scroll = new ScrollView(w.activity);
        scroll.setVerticalScrollBarEnabled(false);
        body = w.column();
        final LinearLayout content = body;
        w.pad(content, 20, 12, 20, 24);
        scroll.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            int gutter = Math.max(w.dp(r - l >= w.dp(600) ? 32 : 20), (r - l - w.dp(760)) / 2);
            if (content.getPaddingLeft() != gutter)
                content.setPadding(gutter, w.dp(12), gutter, w.dp(24));
        });
        scroll.addView(content);
        viewport.addView(scroll, MATCH, MATCH);
        if (!animate) return;

        boolean tab = motion == Motion.TAB;
        int direction = viewport.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -1 : 1;
        if (motion == Motion.BACK) direction = -direction;
        scroll.setAlpha(0f);
        boolean enter = motion == Motion.ENTER;
        scroll.setTranslationY(enter ? w.dp(18) : 0);
        scroll.setTranslationX(enter || tab ? 0 : direction * w.dp(28));
        scroll.setScaleX(tab ? .985f : 1f);
        scroll.setScaleY(tab ? .985f : 1f);
        scroll.animate().alpha(1f).translationX(0f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(enter ? 290 : tab ? 200 : 235).setInterpolator(ENTER).start();
        old.animate().alpha(0f).translationX(tab ? 0 : -direction * w.dp(10))
                .setDuration(100).withEndAction(() -> {
                    viewport.getOverlay().remove(old);
                    if (outgoing == old) outgoing = null;
                }).start();
    }

    void nav(int active, boolean unread) {
        showNavigation = active >= 0;
        int width = w.activity.getResources().getConfiguration().screenWidthDp;
        boolean wide = width >= 600;
        if (showNavigation && (navigation == null || wide != rail || w.dark != navigationDark
                || navigationAccent != w.blue)) {
            if (navigation != null) (rail ? root : page).removeView(navigation);
            rail = wide;
            navigationDark = w.dark;
            navigationAccent = w.blue;
            navigation = new NavigationDock(w, rail, select);
            if (rail) {
                var params = new LinearLayout.LayoutParams(w.dp(68), w.dp(292));
                params.gravity = Gravity.CENTER_VERTICAL;
                params.setMarginStart(w.dp(10));
                root.addView(navigation, 0, params);
            } else {
                int inset = w.dp(width < 360 ? 13 : 20);
                var params = new LinearLayout.LayoutParams(MATCH, w.dp(64));
                params.setMargins(inset, w.dp(7), inset, w.dp(9));
                page.addView(navigation, params);
            }
        }
        if (showNavigation) {
            navigation.select(active);
            navigation.unread(unread);
        }
        updateNavigationVisibility();
    }

    private void updateNavigationVisibility() {
        if (navigation == null) return;
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(root);
        boolean ime = insets != null && insets.isVisible(WindowInsetsCompat.Type.ime());
        navigation.setVisibility(showNavigation && (rail || !ime) ? View.VISIBLE : View.GONE);
    }
}
