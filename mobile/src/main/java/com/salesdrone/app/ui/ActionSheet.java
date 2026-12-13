package com.salesdrone.app.ui;

import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.salesdrone.app.R;

/** Native, scrollable bottom sheet with a fixed heading and reachable primary action. */
final class ActionSheet {
    final LinearLayout content;
    private final Widgets w;
    private final LinearLayout panel;
    private final BottomSheetDialog dialog;
    private final ScrollView scroll;
    private final android.widget.TextView heading;
    private final View close;
    private View footer;

    ActionSheet(Widgets widgets, String title) {
        w = widgets;
        var context = new ContextThemeWrapper(w.activity, w.dark
                ? com.google.android.material.R.style.Theme_Material3_Dark_NoActionBar
                : com.google.android.material.R.style.Theme_Material3_Light_NoActionBar);
        dialog = new BottomSheetDialog(context);
        panel = w.column();
        var panelBackground = w.surface(w.paper, 0, false);
        int radius = w.dp(28);
        panelBackground.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        panel.setBackground(panelBackground);
        w.pad(panel, w.narrow() ? 16 : 21, 10, w.narrow() ? 16 : 21, 14);
        var handle = new View(context);
        handle.setBackground(w.surface(w.line, 2, false));
        var center = new LinearLayout.LayoutParams(w.dp(34), w.dp(4));
        center.gravity = Gravity.CENTER_HORIZONTAL;
        panel.addView(handle, center);
        var head = w.row();
        heading = w.text(title, 21, w.ink, true);
        heading.setAccessibilityHeading(true);
        head.addView(heading, w.grow());
        close = w.iconButton(R.drawable.sd_close, "Close", w.ink, false, this::dismiss);
        head.addView(close, w.dp(48), w.dp(48));
        w.add(panel, head, 3);
        scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        content = w.column();
        w.pad(content, 0, 8, 0, 9);
        scroll.addView(content);
        panel.addView(scroll, new LinearLayout.LayoutParams(Widgets.MATCH, Widgets.WRAP, 1));
        dialog.setContentView(panel);
        dialog.setTitle(title);
        dialog.getBehavior().setMaxWidth(w.dp(620));
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    void contact(String leadId, String avatarId, String name, String subtitle) {
        var row = w.row();
        w.avatars.addTo(row, leadId, avatarId, 44);
        var text = w.column();
        text.addView(w.text(name, 16, w.ink, true));
        if (!subtitle.isEmpty()) w.add(text, w.text(subtitle, 14, w.muted, false), 2);
        row.addView(text, w.grow());
        w.pad(row, 0, 4, 0, 13);
        w.add(content, row, 0);
    }

    void option(int icon, String title, String subtitle, Runnable click) {
        if (content.getChildCount() != 0) w.rule(content);
        w.add(content, w.item(icon, title, subtitle, () -> { dismiss(); click.run(); }), 0);
    }

    void choice(String title, boolean selected, Runnable choose) {
        if (content.getChildCount() != 0) w.rule(content);
        var row = w.row();
        row.setMinimumHeight(w.dp(58));
        row.setSelected(selected);
        w.clickable(row, w.paper, 12, false, () -> { dismiss(); choose.run(); });
        row.addView(w.text(title, 16, selected ? w.blue : w.ink, true), w.grow());
        row.addView(w.icon(selected ? R.drawable.sd_done : R.drawable.sd_circle, selected ? w.blue : w.muted),
                w.dp(22), w.dp(22));
        w.add(content, row, 0);
    }

    void footer(View action) {
        if (footer != null) panel.removeView(footer);
        footer = action;
        if (action != null) w.add(panel, action, 10);
    }

    void title(String text) {
        heading.setText(text);
        dialog.setTitle(text);
    }

    void reset() {
        content.removeAllViews();
        footer(null);
    }

    // Route Back through the same unsaved-draft and in-flight write guards as the full screen.
    void showEditor(Runnable leave) {
        dialog.setCancelable(false);
        dialog.getBehavior().setDraggable(false);
        close.setOnClickListener(v -> leave.run());
        dialog.getOnBackPressedDispatcher().addCallback(new androidx.activity.OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { leave.run(); }
        });
        show();
    }
    void dismiss() { dialog.dismiss(); }

    void show() {
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.show();
        ((View) panel.getParent()).setBackgroundColor(android.graphics.Color.TRANSPARENT);
        dialog.getWindow().setNavigationBarColor(w.paper);
    }
}
