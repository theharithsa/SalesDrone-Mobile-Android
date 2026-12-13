package com.salesdrone.app.ui;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.appcompat.content.res.AppCompatResources;

import com.salesdrone.app.R;
import com.salesdrone.app.data.LeadIcons;

import java.lang.ref.WeakReference;
import java.util.function.Consumer;

/** Displays the shared lead icon, independent of the signed-in user's Google photo. */
final class LeadAvatar {
    private final Widgets w;

    LeadAvatar(Widgets w) { this.w = w; }

    void addTo(LinearLayout row, String leadId, String avatarId, int sizeDp) {
        addTo(row, leadId, avatarId, sizeDp, 12);
    }

    void addTo(LinearLayout row, String leadId, String avatarId, int sizeDp, int gap) {
        int index = LeadIcons.resolve(leadId, avatarId);
        if (index == -1) return;
        ImageView image = new ImageView(w.activity);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        display(image, index);
        attach(row, image, sizeDp, gap);
    }

    private void attach(LinearLayout row, ImageView image, int sizeDp, int gap) {
        int size = w.dp(sizeDp);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
        params.setMarginEnd(w.dp(gap));
        row.addView(image, params);
    }

    void addToHeader(LinearLayout row, String leadId, String avatarId, String name, int size, Consumer<String> save) {
        if (leadId == null || leadId.isBlank()) return;
        if (save == null) {
            addTo(row, leadId, avatarId, size);
            return;
        }
        int index = LeadIcons.resolve(leadId, avatarId);
        ImageButton icon = new ImageButton(w.activity);
        icon.setContentDescription("Change lead avatar");
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setForeground(editBadge());
        icon.setForegroundGravity(Gravity.BOTTOM | Gravity.END);
        w.clickable(icon, Color.TRANSPARENT, 30, false, () -> choose(index, leadId, avatarId, name, save));
        icon.setPadding(0, 0, 0, 0);
        display(icon, index);
        attach(row, icon, size, 12);
    }

    private Drawable editBadge() {
        var disk = new GradientDrawable();
        disk.setShape(GradientDrawable.OVAL);
        disk.setSize(w.dp(24), w.dp(24));
        disk.setColor(w.blue);
        disk.setStroke(w.dp(1.5f), w.paper);
        Drawable pencil = AppCompatResources.getDrawable(w.activity, R.drawable.ui_edit_lead_avatar).mutate();
        pencil.setTint(w.paper);
        var badge = new LayerDrawable(new Drawable[]{disk, pencil});
        badge.setLayerGravity(1, Gravity.CENTER);
        return badge;
    }

    private void display(ImageView view, int index) {
        WeakReference<ImageView> target = new WeakReference<>(view);
        int accent = w.blue;
        Bitmap current = LeadIcons.get(view.getContext()).load(index, full -> {
            ImageView image = target.get();
            if (image != null) show(image, full, accent);
        });
        show(view, current, accent);
    }

    private static void show(ImageView image, Bitmap bitmap, int accent) {
        if (!image.isSelected()) {
            image.setImageBitmap(bitmap);
            return;
        }
        var icon = new BitmapDrawable(image.getResources(), bitmap);
        int stroke = Math.max(1, icon.getIntrinsicWidth() / 24);
        int inset = stroke * 2;
        var ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setStroke(stroke, accent);
        var layers = new LayerDrawable(new Drawable[]{ring, icon});
        layers.setPaddingMode(LayerDrawable.PADDING_MODE_STACK);
        layers.setLayerInset(1, inset, inset, inset, inset);
        image.setImageDrawable(layers);
    }

    private void choose(int current, String leadId, String explicit, String name, Consumer<String> save) {
        LeadIcons icons = LeadIcons.get(w.activity);
        var dialog = new ActionSheet(w, "Lead icon");
        dialog.contact(leadId, explicit, name, "Choose a lead icon");
        var content = dialog.content;
        w.rule(content);
        dialog.footer(w.button("Use default", false, () -> {
            dialog.dismiss();
            if (!explicit.isEmpty()) save.accept(null);
        }));
        for (int start = 0; start < LeadIcons.COUNT; start += 5) {
            LinearLayout line = w.row();
            w.add(content, line, start == 0 ? 10 : 0);
            for (int i = start; i < start + 5; i++) {
                String id = icons.id(i);
                var option = new ImageButton(w.activity);
                option.setScaleType(ImageView.ScaleType.FIT_CENTER);
                option.setContentDescription(icons.label(i) + ", " + (i + 1) + " of " + LeadIcons.COUNT);
                option.setSelected(i == current);
                w.clickable(option, Color.TRANSPARENT, 30, false, () -> {
                    dialog.dismiss();
                    if (!id.equals(explicit)) save.accept(id);
                });
                int padding = w.dp(i == current ? 0 : 4);
                option.setPadding(padding, padding, padding, padding);
                display(option, i);
                line.addView(option, new LinearLayout.LayoutParams(0, w.dp(w.narrow() ? 55 : 70), 1));
            }
        }
        dialog.show();
    }
}
