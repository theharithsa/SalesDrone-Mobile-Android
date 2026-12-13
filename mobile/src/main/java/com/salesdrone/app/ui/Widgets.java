package com.salesdrone.app.ui;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.widget.FrameLayout;
import com.salesdrone.app.R;
import java.util.List;
import java.util.function.IntConsumer;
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
    final LeadAvatar avatars;
    boolean dark;
    float scale = 1f;
    boolean book;
    Typeface face = Typeface.DEFAULT;
    int paper, card, ink, muted, line, blue, pale, neutral, green, violet, amber;

    Widgets(Activity activity) {
        this.activity = activity;
        avatars = new LeadAvatar(this);
    }
    void theme(boolean isDark) {
        dark = isDark;
        paper = color(isDark ? "#11151D" : "#FFFFFF");
        card = color(isDark ? "#19212E" : "#FFFFFF");
        ink = color(isDark ? "#F1F5FC" : "#151D2C");
        muted = color(isDark ? "#B8C3D2" : "#516074");
        line = color(isDark ? "#343E4C" : "#E1E6EE");
        blue = color(isDark ? "#A2C2FF" : "#1659D5");
        pale = color(isDark ? "#1B2B47" : "#EEF4FF");
        neutral = color(isDark ? "#202734" : "#F4F6F9");
        green = color(isDark ? "#85D6B9" : "#09684D");
        violet = color(isDark ? "#C9B5FF" : "#664BB3");
        amber = color(isDark ? "#F9C590" : "#945118");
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
        v.setTypeface(Typeface.create(face, bold ? 675 : 480, false));
        v.setIncludeFontPadding(false);
        v.setLineSpacing(dp(2), 1f);
        v.setLetterSpacing(-.012f);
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
        b.setTypeface(Typeface.create(face, 640, false));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setGravity(Gravity.CENTER);
        b.setLetterSpacing(-.01f);
        b.setTextColor(primary ? (dark ? paper : Color.WHITE) : blue);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setStateListAnimator(null);
        clickable(b, primary ? blue : neutral, 26, false, action);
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
        e.setGravity((multi ? Gravity.TOP : Gravity.CENTER_VERTICAL) | Gravity.START);
        e.setMinHeight(dp(multi ? 116 : 52));
        e.setBackground(surface(card, 15, true));
        pad(e, 12, 12, 12, 12);
        e.setText(value);
        e.setSaveEnabled(false);
        return e;
    }
    int screenWidth() { return activity.getResources().getConfiguration().screenWidthDp; }
    float textScale() { return scale * activity.getResources().getConfiguration().fontScale; }
    boolean narrow() { return screenWidth() < 360 || textScale() > 1.2f; }

    LinearLayout.LayoutParams slot(int gap) {
        var p = grow();
        p.height = MATCH;
        p.setMarginStart(dp(gap));
        return p;
    }

    void rule(LinearLayout parent) {
        View rule = new View(activity);
        rule.setBackgroundColor(line);
        parent.addView(rule, MATCH, Math.max(1, dp(.65f)));
    }

    Drawable symbol(int res, int tint, int size) {
        Drawable d = androidx.appcompat.content.res.AppCompatResources.getDrawable(activity, res).mutate();
        d.setTint(tint);
        d.setBounds(0, 0, dp(size), dp(size));
        return d;
    }

    void leading(TextView label, int res, int size) {
        label.setCompoundDrawablesRelative(symbol(res, label.getCurrentTextColor(), size), null, null, null);
        label.setCompoundDrawablePadding(dp(7));
    }

    ImageView iconButton(int res, String label, int tint, boolean filled, Runnable press) {
        ImageView icon = icon(res, tint);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        icon.setContentDescription(label);
        clickable(icon, Color.TRANSPARENT, 24, false, press);
        if (filled) icon.setBackground(new android.graphics.drawable.InsetDrawable(
                new RippleDrawable(ColorStateList.valueOf(0x221658CE), surface(neutral, 22, false), null), dp(4)));
        pad(icon, 13, 13, 13, 13);
        icon.setMinimumHeight(dp(48));
        icon.setMinimumWidth(dp(48));
        return icon;
    }

    TextView link(String label, Runnable press) {
        TextView v = text(label, 14, blue, true);
        v.setGravity(Gravity.CENTER);
        v.setMinimumHeight(dp(48));
        v.setMinimumWidth(dp(48));
        clickable(v, paper, 14, false, press);
        pad(v, 5, 0, 5, 0);
        return v;
    }

    LinearLayout pill(String title, int image, boolean primary, Runnable press) {
        var line = row();
        int color = primary ? (dark ? paper : Color.WHITE) : blue;
        clickable(line, primary ? blue : paper, 28, false, press);
        line.setMinimumHeight(dp(48));
        line.setContentDescription(title);
        line.setGravity(Gravity.CENTER);
        pad(line, 6, 7, 6, 7);
        line.addView(icon(image, color), dp(18), dp(18));
        var label = text(title, 14.5f, color, true);
        label.setGravity(Gravity.CENTER);
        pad(label, 7, 0, 0, 0);
        line.addView(label, WRAP, WRAP);
        return line;
    }

    LinearLayout top(String title, String action, int icon, Runnable press) {
        var row = row();
        row.setMinimumHeight(dp(52));
        TextView name = heading(title);
        if (narrow()) name.setTextSize(26 * scale);
        row.addView(name, grow());
        if (press != null) {
            Button button = button(action, true, press);
            button.setTextSize((narrow() ? 14 : 15) * scale);
            button.setMaxWidth(dp(Math.min(190, screenWidth()/2)));
            button.setMinimumWidth(dp(narrow() ? 110 : 124));
            pad(button, 12, 6, 12, 6);
            leading(button, icon, 18);
            row.addView(button, WRAP, WRAP);
        }
        return row;
    }

    LinearLayout group(String title, String action, Runnable press) {
        var line = row();
        var label = text(title, 18, ink, true);
        label.setLetterSpacing(-.027f);
        label.setAccessibilityHeading(true);
        line.setMinimumHeight(dp(48));
        line.addView(label, grow());
        if (press != null) {
            TextView button = link(action, press);
            button.setCompoundDrawablesRelative(null, null, symbol(R.drawable.ui_arrow, blue, 16), null);
            button.setCompoundDrawablePadding(dp(3));
            pad(button, 4, 0, 0, 0);
            line.addView(button, WRAP, WRAP);
        }
        return line;
    }

    EditText search(String hint, String value) {
        EditText input = input(value, false);
        input.setBackground(surface(neutral, 16, false));
        input.setCompoundDrawablesRelative(symbol(R.drawable.sd_search, muted, 19), null, null, null);
        input.setCompoundDrawablePadding(dp(9));
        input.setHint(hint);
        input.setContentDescription(hint);
        input.setMinHeight(dp(50));
        pad(input, 14, 8, 10, 8);
        return input;
    }

    enum TabStyle { UNDERLINE, CHIPS, SEGMENT }
    LinearLayout tabs(List<String> labels, int selected, TabStyle style, String prefix, IntConsumer pick) {
        var strip = column();
        boolean segment = style == TabStyle.SEGMENT;
        boolean underline = style == TabStyle.UNDERLINE;
        if (segment) {
            strip.setBackground(surface(neutral, 16, false));
            pad(strip, 4, 4, 4, 4);
        }
        int cols = labels.size();
        // Let long workspace-specific stage names and magnified type wrap in equal cells.
        if (cols == 4 && (screenWidth() < 370 && textScale() > 1.15f || textScale() > 1.4f)) cols = 2;
        for (int start = 0; start < labels.size(); start += cols) {
            var line = row();
            for (int i = start; i < Math.min(start + cols, labels.size()); i++) {
                int index = i;
                boolean on = i == selected;
                var cell = column();
                cell.setGravity(Gravity.CENTER);
                cell.setMinimumHeight(dp(48));
                cell.setSelected(on);
                cell.setContentDescription(prefix + labels.get(i));
                int background = underline ? paper : segment ? (on ? card : neutral) : (on ? blue : neutral);
                clickable(cell, background, underline ? 0 : segment ? 13 : 22, false, () -> pick.accept(index));
                if (!segment && !underline)
                    cell.setBackground(new android.graphics.drawable.InsetDrawable(
                            (Drawable)cell.getBackground(), 0, dp(5), 0, dp(5)));
                int color = on ? (underline ? blue : segment ? ink : dark ? paper : Color.WHITE) : muted;
                var title = text(labels.get(i), narrow() ? 13 : 14, color, on);
                title.setGravity(Gravity.CENTER);
                pad(title, 2, 7, 2, 7);
                cell.addView(title, new LinearLayout.LayoutParams(MATCH, 0, 1));
                if (underline) {
                    View mark = new View(activity);
                    mark.setBackground(surface(on ? blue : Color.TRANSPARENT, 2, false));
                    cell.addView(mark, dp(narrow() ? 41 : 54), dp(3));
                }
                line.addView(cell, slot(i == start || underline ? 0 : segment ? 3 : 6));
            }
            add(strip, line, 0);
            if (underline) rule(strip);
        }
        return strip;
    }

    LinearLayout item(int icon, String title, String secondary, Runnable open) {
        var row = row();
        row.setMinimumHeight(dp(60));
        if (open != null) clickable(row, paper, 12, false, open);
        pad(row, 0, 11, 0, 11);
        if (icon != 0) {
            var tile = icon(icon, muted);
            tile.setBackground(surface(neutral, 12, false));
            pad(tile, 8, 8, 8, 8);
            row.addView(tile, dp(36), dp(36));
        }
        var words = column();
        pad(words, icon == 0 ? 0 : 13, 0, 8, 0);
        words.addView(text(title, 15.5f, ink, true));
        if (!secondary.isBlank()) add(words, text(secondary, 14, muted, false), 4);
        row.addView(words, grow());
        if (open != null) row.addView(icon(R.drawable.ui_arrow, muted), dp(17), dp(17));
        return row;
    }

    TextView phase(String stage, boolean editable) {
        String value = stage.toLowerCase(java.util.Locale.ROOT);
        int tint = switch (value) {
            case "qualified", "won", "converted" -> green;
            case "proposal", "working", "negotiation" -> violet;
            case "closed", "lost" -> muted;
            default -> blue;
        };
        var badge = text(stage, 12, tint, true);
        badge.setGravity(Gravity.CENTER);
        badge.setMaxWidth(dp(Math.max(editable ? 123 : 96, Math.min(160, screenWidth() / 3))));
        var dot = surface(tint, 3, false);
        dot.setBounds(0, 0, dp(5), dp(5));
        badge.setCompoundDrawablesRelative(dot, null, editable ? symbol(R.drawable.sd_down, tint, 15) : null, null);
        badge.setCompoundDrawablePadding(dp(5));
        badge.setBackground(surface(androidx.core.graphics.ColorUtils.blendARGB(paper, tint, dark ? .17f : .095f), 20, false));
        pad(badge, 10, 6, 10, 6);
        return badge;
    }

    ImageView icon(int resource, int tint) {
        ImageView v = new ImageView(activity);
        v.setImageResource(resource);
        v.setColorFilter(tint);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }
}
