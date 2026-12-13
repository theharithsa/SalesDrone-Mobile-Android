package com.salesdrone.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Two bars per calendar day, on a common zero-based scale. */
final class OutreachChart extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int[] calls, leads;
    private int callColor, leadColor, gridColor;
    private int peak;

    public OutreachChart(Context context) {
        super(context);
    }

    static void addTo(Widgets w, LinearLayout panel, List<JSONObject> days) {
        OutreachChart chart = new OutreachChart(w.activity);
        chart.bind(w, days);
        LinearLayout legend = w.row();
        legend.addView(w.text("● Calls  " + Arrays.stream(chart.calls).sum(), 13, chart.callColor, true));
        TextView leads = w.text("● New leads  " + Arrays.stream(chart.leads).sum(), 13, chart.leadColor, true);
        w.pad(leads, 15, 0, 0, 0);
        legend.addView(leads);
        w.add(panel, legend, 10);
        if (chart.peak == 0) {
            w.add(panel, w.text("No calls or new leads in this period.", 13, w.muted, false), 8);
            return;
        }
        panel.addView(chart, Widgets.MATCH, w.dp(74));
        LinearLayout dates = w.row();
        dates.addView(w.text(dayLabel(days.get(0)), 12, w.muted, false), w.grow());
        if (days.size() > 1) dates.addView(w.text(dayLabel(days.get(days.size() - 1)), 12, w.muted, false));
        panel.addView(dates);
    }

    private static String dayLabel(JSONObject day) {
        String date = day.optString("date");
        try {
            return LocalDate.parse(date).format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()));
        } catch (DateTimeException invalid) {
            return date;
        }
    }

    private void bind(Widgets w, List<JSONObject> days) {
        calls = new int[days.size()];
        leads = new int[days.size()];
        callColor = w.blue;
        leadColor = Widgets.color(w.dark ? "#FFBA87" : "#AD5225");
        gridColor = w.line;
        StringBuilder description = new StringBuilder("Outreach activity");
        for (int i = 0; i < days.size(); i++) {
            JSONObject day = days.get(i);
            calls[i] = day.optInt("calls");
            leads[i] = day.optInt("newLeads");
            peak = Math.max(peak, Math.max(calls[i], leads[i]));
            description.append(". ").append(dayLabel(day)).append(", ").append(calls[i])
                    .append(" calls, ").append(day.optInt("connected")).append(" connected, ")
                    .append(leads[i]).append(" new leads");
        }
        setContentDescription(description);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (peak == 0) return;
        float slot = (float) getWidth() / calls.length;
        float baseline = getHeight() * .91f;
        float scale = getHeight() * .78f / peak;
        paint.setColor(gridColor);
        paint.setStrokeWidth(getResources().getDisplayMetrics().density);
        canvas.drawLine(0, baseline, getWidth(), baseline, paint);
        for (int i = 0; i < calls.length; i++) {
            float center = (i + .5f) * slot;
            bar(canvas, center - slot * .2f, slot * .32f, baseline, calls[i] * scale, callColor);
            bar(canvas, center + slot * .2f, slot * .32f, baseline, leads[i] * scale, leadColor);
        }
    }

    private void bar(Canvas canvas, float x, float width, float baseline, float height, int color) {
        if (height <= 0) return;
        paint.setColor(color);
        float r = width * .5f;
        canvas.drawRoundRect(x - r, baseline - height, x + r, baseline, r, r, paint);
    }
}
