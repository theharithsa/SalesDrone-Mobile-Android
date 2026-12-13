package com.salesdrone.app.ui;

import android.graphics.Bitmap;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Locale;

/** One account, one in-memory photo. The header and Settings use this in turn. */
final class AccountAvatar {
    private final String initials;
    private Bitmap photo;
    private WeakReference<ImageView> visiblePhoto = new WeakReference<>(null);

    AccountAvatar(String name) {
        StringBuilder letters = new StringBuilder();
        for (String word : name.trim().split("\\s+")) {
            if (!word.isEmpty()) letters.appendCodePoint(word.codePointAt(0));
            if (letters.codePointCount(0, letters.length()) == 2) break;
        }
        initials = letters.length() == 0 ? "Me" : letters.toString().toUpperCase(Locale.getDefault());
    }

    void setPhoto(Bitmap bitmap) {
        photo = bitmap;
        ImageView target = visiblePhoto.get();
        if (target != null) {
            target.setImageBitmap(bitmap);
            target.setVisibility(View.VISIBLE);
        }
    }

    FrameLayout view(Widgets w, int size) {
        FrameLayout circle = new FrameLayout(w.activity);
        circle.setBackground(w.surface(w.pale, size / 2, false));
        circle.setClipToOutline(true);
        TextView label = w.text(initials, size * .33f, w.ink, true);
        label.setGravity(Gravity.CENTER);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        circle.addView(label, Widgets.MATCH, Widgets.MATCH);
        ImageView image = new ImageView(w.activity);
        image.setBackgroundColor(w.pale);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (photo == null) image.setVisibility(View.GONE);
        else image.setImageBitmap(photo);
        circle.addView(image, Widgets.MATCH, Widgets.MATCH);
        visiblePhoto = new WeakReference<>(image);
        return circle;
    }
}
