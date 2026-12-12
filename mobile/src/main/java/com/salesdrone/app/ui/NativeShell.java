package com.salesdrone.app.ui;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.view.ContextThemeWrapper;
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
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigation.NavigationBarView;
import com.google.android.material.navigationrail.NavigationRailView;
import com.salesdrone.app.R;
import java.util.Objects;
import java.util.function.IntConsumer;

/** Persistent screen chrome. Only a destination change replaces the scrolling page. */
final class NativeShell {
    enum Motion { SAME, REPLACE, ENTER, TAB, FORWARD, BACK }
    private static final int[] TABS = {R.id.nav_today, R.id.nav_leads, R.id.nav_review, R.id.nav_tasks};
    private static final int MATCH = Widgets.MATCH, WRAP = Widgets.WRAP;
    private static final PathInterpolator ENTER = new PathInterpolator(.2f, 0f, 0f, 1f);

    private final Widgets w;
    private final IntConsumer select;
    private LinearLayout root, page, header;
    private FrameLayout viewport;
    private ScrollView outgoing;
    private NavigationBarView navigation;
    private boolean rail, compactLabels, navigationDark, showNavigation, headerDark;
    private float headerFontScale, navigationFontScale;
    private int headerAccent, navigationAccent;
    private android.graphics.Typeface headerFace;
    private String headerBack, headerInitials;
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

    void begin(Motion motion, String previous, String initials, Runnable back, Runnable workspace) {
        if (root == null) createFrame();
        root.setBackgroundColor(w.paper);
        float fontScale = w.activity.getResources().getConfiguration().fontScale * w.scale;
        if (header.getChildCount() == 0 || headerDark != w.dark || headerAccent != w.blue || headerFace != w.face || headerFontScale != fontScale
                || !Objects.equals(headerBack, previous) || !Objects.equals(headerInitials, initials)) {
            headerBack = previous;
            headerInitials = initials;
            headerDark = w.dark;
            headerFace = w.face;
            headerAccent = w.blue;
            headerFontScale = fontScale;
            setHeader(previous, initials, back, workspace);
        }
        if (motion != Motion.SAME || scroll == null) {
            replacePage(motion);
        } else {
            body.removeAllViews();
        }
        scroll.setBackgroundColor(w.paper);
    }

    private void setHeader(String previous, String initials, Runnable back, Runnable workspace) {
        header.removeAllViews();
        LinearLayout name = w.row();
        if (previous == null) {
            ImageView mark = new ImageView(w.activity);
            mark.setImageResource(R.drawable.ui_mark);
            if (w.dark) mark.setColorFilter(w.ink);
            name.addView(mark, w.dp(30), w.dp(30));
            TextView brand = w.text("SalesDrone", 20, w.ink, true);
            w.pad(brand, 8, 0, 0, 0);
            name.addView(brand);
        } else {
            name.addView(w.icon(R.drawable.ui_back, w.blue), w.dp(22), w.dp(22));
            TextView text = w.text(previous, 15, w.blue, true);
            w.pad(text, 6, 0, 0, 0);
            name.addView(text);
            name.setMinimumHeight(w.dp(48));
            name.setContentDescription("Back to " + previous);
            w.clickable(name, w.paper, 12, false, back);
        }
        header.addView(name, w.grow());
        if (initials != null) {
            TextView profile = w.text(initials, 13, w.ink, true);
            profile.setGravity(Gravity.CENTER);
            profile.setContentDescription("Open workspace");
            w.clickable(profile, w.pale, 24, false, workspace);
            header.addView(profile, w.dp(48), w.dp(48));
        }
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

    void nav(int active) {
        showNavigation = active >= 0;
        int width = w.activity.getResources().getConfiguration().screenWidthDp;
        boolean wide = width >= 600;
        float fontScale = w.activity.getResources().getConfiguration().fontScale * w.scale;
        boolean narrowWithLargeText = width < 360 && fontScale >= 1.6f;
        if (showNavigation && (navigation == null || wide != rail || w.dark != navigationDark || navigationAccent != w.blue
                || navigationFontScale != fontScale || narrowWithLargeText != compactLabels)) {
            if (navigation != null) {
                (rail ? root : page).removeView(navigation);
            }
            rail = wide;
            compactLabels = narrowWithLargeText;
            navigationDark = w.dark;
            navigationAccent = w.blue;
            navigationFontScale = fontScale;
            createNavigation();
        }
        if (showNavigation) {
            // setChecked updates the Material indicator without triggering another route change.
            navigation.getMenu().findItem(TABS[active]).setChecked(true);
        }
        updateNavigationVisibility();
    }

    private void createNavigation() {
        ContextThemeWrapper theme = new ContextThemeWrapper(w.activity,
                w.dark ? com.google.android.material.R.style.Theme_Material3_Dark_NoActionBar
                       : com.google.android.material.R.style.Theme_Material3_Light_NoActionBar);
        if (rail) {
            NavigationRailView side = new NavigationRailView(theme);
            side.setMenuGravity(Gravity.CENTER);
            navigation = side;
        } else {
            BottomNavigationView bottom = new BottomNavigationView(theme);
            bottom.setItemHorizontalTranslationEnabled(false);
            navigation = bottom;
        }
        navigation.inflateMenu(R.menu.sales_destinations);
        navigation.setElevation(rail ? 0f : w.dp(2));
        navigation.setBackground(w.surface(androidx.core.graphics.ColorUtils.setAlphaComponent(w.card, w.dark ? 236 : 244), 24, true));
        navigation.setClipToOutline(true);
        navigation.setLabelVisibilityMode(NavigationBarView.LABEL_VISIBILITY_LABELED);
        if (compactLabels) {
            int labelStyle = com.google.android.material.R.style.TextAppearance_Material3_LabelSmall;
            navigation.setItemTextAppearanceActive(labelStyle);
            navigation.setItemTextAppearanceInactive(labelStyle);
        }
        navigation.setLabelFontScalingEnabled(true);
        navigation.setLabelMaxLines(2);
        navigation.setItemIconSize(w.dp(24));
        navigation.setItemActiveIndicatorColor(ColorStateList.valueOf(w.pale));
        int[][] states = {{android.R.attr.state_checked}, {}};
        ColorStateList colors = new ColorStateList(states, new int[]{w.blue, w.muted});
        navigation.setItemIconTintList(colors);
        navigation.setItemTextColor(colors);
        navigation.setOnItemSelectedListener(item -> {
            select.accept(item.getOrder());
            // SalesUi checks the resulting route (and may refuse to navigate during a write).
            return false;
        });
        navigation.setOnItemReselectedListener(item -> select.accept(item.getOrder()));
        LinearLayout.LayoutParams lp = rail
                ? new LinearLayout.LayoutParams(w.dp(96), MATCH)
                : new LinearLayout.LayoutParams(MATCH, WRAP);
        if (rail) {
            lp.setMargins(0, w.dp(8), 0, w.dp(8));
            lp.setMarginStart(w.dp(8));
            root.addView(navigation, 0, lp);
        } else {
            int side = w.dp(compactLabels ? 4 : 12);
            lp.setMargins(side, w.dp(4), side, w.dp(6));
            page.addView(navigation, lp);
        }
    }

    private void updateNavigationVisibility() {
        if (navigation == null) return;
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(root);
        boolean ime = insets != null && insets.isVisible(WindowInsetsCompat.Type.ime());
        navigation.setVisibility(showNavigation && (rail || !ime) ? View.VISIBLE : View.GONE);
    }
}
