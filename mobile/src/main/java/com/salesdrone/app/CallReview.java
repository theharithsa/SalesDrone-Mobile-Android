package com.salesdrone.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CallLog;
import android.telephony.PhoneNumberUtils;
import android.widget.Toast;
import java.text.DateFormat;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** On-demand, single-lead call picker for a managed internal build. No background receiver. */
final class CallReview {
    static final int PERMISSION = 4203;
    interface Selection {
        void selected(String leadId, int seconds, String direction, long when);
    }
    private final Activity activity;
    private final Selection selection;
    private String lead;
    private String number;
    private int generation;

    CallReview(Activity activity, Selection selection) {
        this.activity = activity;
        this.selection = selection;
    }

    void clear() {
        generation++;
        lead = null;
        number = null;
    }

    void open(String id, String phone) {
        clear();
        lead = id;
        number = phone;
        new AlertDialog.Builder(activity)
                .setTitle("Review calls with this lead")
                .setMessage(
                        "Look up this phone number in the last seven days of device call history. Pick one "
                        + "call and review its date, direction and duration before saving to SalesDrone.")
                .setNegativeButton("Cancel", (dialog, which) -> clear())
                .setPositiveButton("Look up calls",
                        (dialog, which) -> {
                            if (activity.checkSelfPermission(Manifest.permission.READ_CALL_LOG)
                                    == PackageManager.PERMISSION_GRANTED)
                                load();
                            else
                                activity.requestPermissions(
                                        new String[] {Manifest.permission.READ_CALL_LOG}, PERMISSION);
                        })
                .setOnCancelListener(dialog -> clear())
                .show();
    }

    void permission(boolean granted) {
        if (lead == null)
            return;
        if (granted)
            load();
        else {
            clear();
            toast("Call history is off. Use Log call for manual entry.");
        }
    }

    private record Entry(long when, int seconds, String direction) {}
    private void load() {
        final String selectedId = lead, selectedNumber = number;
        final int token = generation;
        if (selectedNumber == null || selectedId == null)
            return;
        new Thread(() -> {
            List<Entry> entries = new ArrayList<>();
            Uri uri = CallLog.Calls.CONTENT_FILTER_URI.buildUpon()
                              .appendPath(selectedNumber)
                              .appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, "20")
                              .build();
            String[] columns = {
                    CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE};
            try (Cursor rows = activity.getContentResolver().query(uri, columns, CallLog.Calls.DATE + ">=?",
                         new String[] {
                                 Long.toString(Instant.now().minus(7, ChronoUnit.DAYS).toEpochMilli())},
                         CallLog.Calls.DATE + " DESC")) {
                while (rows != null && rows.moveToNext() && entries.size() < 20) {
                    if (!sameNumber(selectedNumber, rows.getString(0)))
                        continue;
                    String direction = switch (rows.getInt(3)) {
                        case CallLog.Calls.OUTGOING_TYPE -> "Outgoing call";
                        case CallLog.Calls.INCOMING_TYPE -> "Incoming call";
                        case CallLog.Calls.MISSED_TYPE -> "Missed call";
                        default -> "Call";
                    };
                    entries.add(new Entry(rows.getLong(1), Math.max(0, rows.getInt(2)), direction));
                }
            } catch (RuntimeException e) {
                activity.runOnUiThread(() -> {
                    if (token == generation && !activity.isDestroyed())
                        toast("Call history is unavailable. You can log this call manually.");
                });
                return;
            }
            activity.runOnUiThread(() -> {
                if (token != generation || activity.isFinishing() || activity.isDestroyed())
                    return;
                if (entries.isEmpty()) {
                    clear();
                    toast("No matching calls in the last seven days.");
                    return;
                }
                String[] labels = new String[entries.size()];
                DateFormat date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
                for (int i = 0; i < labels.length; i++) {
                    Entry e = entries.get(i);
                    labels[i] = e.direction + " · " + date.format(new Date(e.when)) + " · " + e.seconds
                            + " sec";
                }
                new AlertDialog.Builder(activity)
                        .setTitle("Choose a call")
                        .setItems(labels,
                                (dialog, which) -> {
                                    if (token != generation)
                                        return;
                                    Entry chosen = entries.get(which);
                                    clear();
                                    selection.selected(
                                            selectedId, chosen.seconds, chosen.direction, chosen.when);
                                })
                        .setNegativeButton("Cancel", (dialog, which) -> clear())
                        .setOnCancelListener(dialog -> clear())
                        .show();
            });
        }, "lead-call-review").start();
    }
    private static boolean sameNumber(String first, String second) {
        if (first == null || second == null || first.trim().isEmpty() || second.trim().isEmpty())
            return false;
        if (PhoneNumberUtils.normalizeNumber(first).equals(PhoneNumberUtils.normalizeNumber(second)))
            return true;
        String country = Locale.getDefault().getCountry();
        String normalized = PhoneNumberUtils.formatNumberToE164(first, country);
        return normalized != null
                && normalized.equals(PhoneNumberUtils.formatNumberToE164(second, country));
    }
    private void toast(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }
}
