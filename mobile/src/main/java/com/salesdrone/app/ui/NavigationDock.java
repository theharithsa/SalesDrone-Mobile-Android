package com.salesdrone.app.ui;

import android.animation.ValueAnimator;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import androidx.core.graphics.ColorUtils;
import com.salesdrone.app.R;
import java.util.function.IntConsumer;

/** Shared, label-free phone dock and tablet rail. Positions follow the menu, including in RTL. */
@android.annotation.SuppressLint("ViewConstructor") // Built in code for the current theme and orientation.
final class NavigationDock extends FrameLayout {
    private final Widgets w;
    private final LinearLayout items;
    private final View indicator, badge;
    private final boolean rail;
    private int selected = -1;

    NavigationDock(Widgets w, boolean rail, IntConsumer select) {
        super(w.activity);
        this.w = w;
        this.rail = rail;
        setBackground(w.surface(ColorUtils.setAlphaComponent(w.card, 235), 35, true));
        setElevation(w.dp(5));
        w.pad(this, 7, 7, 7, 7);
        indicator = new View(getContext());
        indicator.setBackground(w.surface(ColorUtils.blendARGB(w.pale, w.blue, .055f), 28, false));
        addView(indicator, 1, 1);
        items = rail ? w.column() : w.row();
        addView(items, Widgets.MATCH, Widgets.MATCH);
        badge = new View(getContext());
        var dot = w.surface(0xffdb3c4d, 6, false);
        dot.setStroke(w.dp(1.5f), w.card);
        badge.setBackground(dot);
        badge.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        badge.setVisibility(INVISIBLE);
        addView(badge, w.dp(9), w.dp(9));
        PopupMenu source = new PopupMenu(getContext(), this);
        source.inflate(R.menu.sales_destinations);
        Menu menu = source.getMenu();
        for (int i = 0; i < menu.size(); i++) {
            var entry = menu.getItem(i);
            ImageButton button = new ImageButton(getContext());
            button.setId(entry.getItemId());
            button.setContentDescription(entry.getTitle());
            button.setTooltipText(entry.getTitle());
            Drawable image = entry.getIcon().mutate();
            button.setImageDrawable(image);
            button.setColorFilter(w.muted);
            button.setScaleType(ImageButton.ScaleType.CENTER_INSIDE);
            button.setPadding(0, 0, 0, 0);
            int index = i;
            w.clickable(button, 0, 26, false, () -> select.accept(index));
            items.addView(button, new LinearLayout.LayoutParams(rail ? Widgets.MATCH : 0,
                    rail ? 0 : Widgets.MATCH, 1));
        }
    }

    void unread(boolean unread) {
        badge.setVisibility(unread ? VISIBLE : INVISIBLE);
        androidx.core.view.ViewCompat.setStateDescription(findViewById(R.id.nav_emails),
                unread ? "Unread conversations" : null);
    }

    void select(int index) {
        if (selected == index) return;
        boolean animate = selected != -1 && isShown() && isLaidOut();
        selected = index;
        for (int i = 0; i < items.getChildCount(); i++) {
            ImageButton button = (ImageButton) items.getChildAt(i);
            button.setSelected(i == selected);
            button.setColorFilter(i == selected ? w.blue : w.muted);
        }
        position(animate);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        View mail = items.findViewById(R.id.nav_emails);
        float offset = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -w.dp(10) : w.dp(10);
        badge.setX(items.getLeft() + mail.getLeft() + (mail.getWidth() - badge.getWidth()) / 2f + offset);
        badge.setY(items.getTop() + mail.getTop() + (mail.getHeight() - badge.getHeight()) / 2f - w.dp(9));
        if (selected < 0) return;
        if (changed) position(false);
        else {
            // FrameLayout resets the indicator bounds. Keep the selection animation in flight.
            View cell = items.getChildAt(selected);
            indicator.layout(0, 0, cell.getWidth(), cell.getHeight());
        }
    }

    private void position(boolean animate) {
        View cell = items.getChildAt(selected);
        if (cell == null || cell.getWidth() == 0) return;
        int x = items.getLeft() + cell.getLeft();
        int y = items.getTop() + cell.getTop();
        indicator.layout(0, 0, cell.getWidth(), cell.getHeight());
        indicator.animate().cancel();
        if (animate && ValueAnimator.areAnimatorsEnabled()) {
            indicator.animate().translationX(x).translationY(y).setDuration(280)
                    .setInterpolator(new PathInterpolator(.22f, .87f, .31f, 1.05f)).start();
        } else {
            indicator.setTranslationX(x);
            indicator.setTranslationY(y);
        }
    }
}
