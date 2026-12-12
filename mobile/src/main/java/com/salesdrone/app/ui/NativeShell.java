package com.salesdrone.app.ui;

import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.salesdrone.app.R;
import java.util.function.Consumer;

/** Keeps both the native keyboard and system bars outside the four-touch-target footer. */
final class NativeShell {
    private static final String[] LABELS = {"Today", "Leads", "Review", "Tasks"};
    private static final int[] ICONS = {
            R.drawable.ui_today, R.drawable.ui_leads, R.drawable.ui_review, R.drawable.ui_tasks};
    final Widgets w;
    LinearLayout root, body;
    ScrollView scroll;
    NativeShell(Widgets widgets) {
        w = widgets;
    }

    void begin(String previous, String initials, Runnable back, Runnable workspace) {
        root = w.column();
        root.setBackgroundColor(w.paper);
        root.setFocusableInTouchMode(true);
        w.activity.setContentView(root);
        LinearLayout header = w.row();
        w.pad(header, 16, 2, 16, 2);
        header.setMinimumHeight(w.dp(54));
        root.addView(header, Widgets.MATCH, Widgets.WRAP);
        LinearLayout name = w.row();
        if (previous == null) {
            ImageView mark = new ImageView(w.activity);
            mark.setImageResource(R.drawable.ui_mark);
            if (w.dark)
                mark.setColorFilter(w.ink);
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
        scroll = new ScrollView(w.activity);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(Widgets.MATCH, 0, 1));
        body = w.column();
        w.pad(body, 20, 12, 20, 20);
        scroll.addView(body);
    }

    void nav(int active, Consumer<Integer> select) {
        boolean large = w.activity.getResources().getConfiguration().fontScale >= 1.65f
                && w.activity.getResources().getConfiguration().screenWidthDp <= 440;
        LinearLayout dock = w.column();
        dock.setBackground(w.surface(w.card, 22, true));
        w.pad(dock, 4, 1, 4, 1);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Widgets.MATCH, Widgets.WRAP);
        lp.setMargins(w.dp(16), w.dp(5), w.dp(16), w.dp(8));
        root.addView(dock, lp);
        LinearLayout row = null;
        for (int i = 0; i < LABELS.length; i++) {
            if (i == 0 || large && i == 2) {
                row = w.row();
                dock.addView(row, Widgets.MATCH, Widgets.WRAP);
            }
            final int index = i;
            boolean chosen = i == active;
            int color = chosen ? w.blue : w.muted;
            FrameLayout area = new FrameLayout(w.activity);
            area.setMinimumHeight(w.dp(62));
            area.setSelected(chosen);
            area.setContentDescription(LABELS[i]);
            w.clickable(area, Color.TRANSPARENT, 16, false, () -> select.accept(index));
            row.addView(area, new LinearLayout.LayoutParams(0, Widgets.WRAP, 1));
            LinearLayout content = large ? w.row() : w.column();
            content.setGravity(Gravity.CENTER);
            content.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            w.pad(content, 2, 9, 2, 7);
            content.setMinimumHeight(w.dp(62));
            content.addView(w.icon(ICONS[i], color), w.dp(22), w.dp(22));
            TextView label = w.text(LABELS[i], 13, color, chosen);
            label.setGravity(Gravity.CENTER);
            w.pad(label, large ? 5 : 0, large ? 0 : 3, 0, 0);
            content.addView(label);
            area.addView(
                    content, new FrameLayout.LayoutParams(Widgets.MATCH, Widgets.WRAP, Gravity.CENTER));
            if (chosen) {
                View marker = new View(w.activity);
                marker.setBackground(w.surface(color, 2, false));
                area.addView(marker,
                        new FrameLayout.LayoutParams(
                                w.dp(24), w.dp(3), Gravity.TOP | Gravity.CENTER_HORIZONTAL));
            }
        }
    }
}
