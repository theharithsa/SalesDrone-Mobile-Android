package com.salesdrone.app.ui;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Widgets {
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    final Activity activity;
    boolean dark;
    float scale = 1f;
    boolean book;
    Typeface face = Typeface.DEFAULT;
    int paper, card, ink, muted, line, blue, pale;

    Widgets(Activity activity) {
        this.activity = activity;
    }
    void theme(boolean isDark) {
        dark = isDark;
        paper = color(isDark ? "#121b27" : "#FFFFFF");
        card = color(isDark ? "#192637" : "#FFFFFF");
        ink = color(isDark ? "#eaf1fb" : "#182b45");
        muted = color(isDark ? "#b4c0d0" : "#536277");
        line = color(isDark ? "#374558" : "#cdd1d2");
        blue = color(isDark ? "#a9cfff" : "#134784");
        pale = color(isDark ? "#284566" : "#e0ebfb");
    }
    void preferences(org.json.JSONObject prefs) {
        org.json.JSONObject p = prefs == null ? new org.json.JSONObject() : prefs;
        scale = Math.max(85, Math.min(125, p.optInt("displayScale", 100))) / 100f;
        book = p.optBoolean("bookMode", false);
        int font = switch (book ? "caveat" : p.optString("fontStyle", "standard")) {
            case "inter" -> com.salesdrone.app.R.font.workspace_inter;
            case "source-sans" -> com.salesdrone.app.R.font.workspace_source_sans;
            case "open-sans" -> com.salesdrone.app.R.font.workspace_open_sans;
            case "lora" -> com.salesdrone.app.R.font.workspace_lora;
            case "source-serif" -> com.salesdrone.app.R.font.workspace_source_serif;
            case "caveat" -> com.salesdrone.app.R.font.workspace_caveat;
            case "patrick-hand" -> com.salesdrone.app.R.font.workspace_patrick_hand;
            default -> com.salesdrone.app.R.font.workspace_standard;
        };
        face = activity.getResources().getFont(font);
        switch (p.optString("accentPalette", "blue")) {
            case "teal" -> { blue=color(dark ? "#9ADCC6":"#146754"); pale=color(dark ? "#234F48":"#D5F3E9"); }
            case "plum" -> { blue=color(dark ? "#D5BCFF":"#684FA1"); pale=color(dark ? "#48365F":"#EEE5FC"); }
            case "clay" -> { blue=color(dark ? "#FFBEA8":"#8B432D"); pale=color(dark ? "#5D3A30":"#FFE7DD"); }
            case "monochrome" -> { blue=ink; pale=color(dark ? "#394450":"#E9ECEF"); }
        }
    }
    static int color(String hex) {
        return Color.parseColor(hex);
    }
    int dp(float n) {
        return Math.round(n * activity.getResources().getDisplayMetrics().density);
    }
    void pad(View view, int l, int t, int r, int b) {
        view.setPadding(dp(l), dp(t), dp(r), dp(b));
    }
    GradientDrawable surface(int fill, int radius, boolean border) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        if (border)
            shape.setStroke(dp(1), line);
        return shape;
    }
    void clickable(View view, int fill, int radius, boolean border, Runnable action) {
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x334fb5ff : 0x22134784),
                surface(fill, radius, border), null));
        view.setOnClickListener(v -> action.run());
        view.setFocusable(true);
    }
    LinearLayout column() {
        LinearLayout v = new LinearLayout(activity);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }
    LinearLayout row() {
        LinearLayout v = new LinearLayout(activity);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    LinearLayout.LayoutParams grow() {
        return new LinearLayout.LayoutParams(0, WRAP, 1);
    }
    TextView text(String value, float size, int color, boolean bold) {
        TextView v = new TextView(activity);
        v.setText(value);
        v.setTextSize(size * scale);
        v.setTextColor(color);
        v.setTypeface(Typeface.create(face, bold ? Typeface.BOLD : Typeface.NORMAL));
        return v;
    }
    TextView heading(String value) {
        TextView v = text(value, 32, ink, true);
        v.setLetterSpacing(-.035f);
        v.setAccessibilityHeading(true);
        return v;
    }
    Button button(String label, boolean primary, Runnable action) {
        Button b = new Button(activity, null, android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false);
        b.setText(label);
        b.setContentDescription(null);
        b.setTextSize(15 * scale);
        b.setTypeface(face);
        b.setTextColor(primary ? (dark ? paper : Color.WHITE) : blue);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setStateListAnimator(null);
        clickable(b, primary ? blue : card, 14, !primary, action);
        pad(b, 14, 8, 14, 8);
        return b;
    }
    void add(LinearLayout parent, View view, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.topMargin = dp(top);
        parent.addView(view, lp);
    }
    EditText input(String value, boolean multi) {
        EditText e = new EditText(activity);
        e.setTextColor(ink);
        e.setHintTextColor(muted);
        e.setTextSize(16 * scale);
        e.setTypeface(face);
        e.setInputType(InputType.TYPE_CLASS_TEXT
                | (multi ? InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                         : InputType.TYPE_TEXT_FLAG_CAP_WORDS));
        e.setSingleLine(!multi);
        if (multi)
            e.setMinLines(3);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setBackground(surface(card, 12, true));
        pad(e, 12, 12, 12, 12);
        e.setText(value);
        e.setSaveEnabled(false);
        return e;
    }
    ImageView icon(int resource, int tint) {
        ImageView v = new ImageView(activity);
        v.setImageResource(resource);
        v.setColorFilter(tint);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }
}
