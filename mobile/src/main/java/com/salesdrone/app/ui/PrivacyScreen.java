package com.salesdrone.app.ui;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Reads the same policy that is published in the store. All policy text is rendered by Android. */
final class PrivacyScreen {
    static void open(Widgets w) {
        var scroll = new ScrollView(w.activity);
        LinearLayout column = w.column();
        w.pad(column,24,12,24,20);
        scroll.setBackgroundColor(w.paper);
        scroll.addView(column);
        try (var in = new BufferedReader(new InputStreamReader(w.activity.getAssets().open("privacy.md"), StandardCharsets.UTF_8))) {
            boolean frontMatter = false;
            for (String line; (line = in.readLine()) != null;) {
                if (line.equals("---")) { frontMatter = !frontMatter; continue; }
                if (frontMatter || line.trim().isEmpty() || line.startsWith("# ")) continue;
                if (line.startsWith("## ")) {
                    TextView heading = w.text(line.substring(3),19,w.ink,true);
                    heading.setAccessibilityHeading(true);
                    w.add(column,heading,18);
                } else if (line.startsWith("[") && line.contains("](") && line.endsWith(")")) {
                    int end = line.indexOf("](");
                    Uri url = Uri.parse(line.substring(end+2,line.length()-1));
                    w.add(column,w.button(line.substring(1,end),true,()->openForm(w,url)),12);
                } else {
                    TextView paragraph = w.text(line,15,w.ink,false);
                    paragraph.setTextIsSelectable(true);
                    w.add(column,paragraph,8);
                }
            }
        } catch (java.io.IOException error) {
            w.add(column,w.text("The privacy policy could not be opened.",16,w.ink,false),8);
        }
        new AlertDialog.Builder(w.activity).setTitle("Privacy & data").setView(scroll)
                .setPositiveButton("Done",null).show();
    }
    private static void openForm(Widgets w, Uri url) {
        try { w.activity.startActivity(new Intent(Intent.ACTION_VIEW,url)); }
        catch (ActivityNotFoundException unavailable) {
            new AlertDialog.Builder(w.activity).setTitle("Open the private request form").setMessage(url.toString())
                    .setPositiveButton("Copy link",(d,i)->w.activity.getSystemService(ClipboardManager.class)
                            .setPrimaryClip(ClipData.newPlainText("SalesDrone privacy",url.toString()))).setNegativeButton("Close",null).show();
        }
    }
    private PrivacyScreen() {}
}
