package com.salesdrone.app.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.salesdrone.app.R;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Shared, immutable SalesDrone artwork. No account details, lead IDs or CRM headers leave this loader. */
public final class LeadIcons {
    public static final int COUNT = 25;
    private static final String ROOT = "https://firebasestorage.googleapis.com/v0/b/"
            + "sales-drone-avinya.firebasestorage.app/o/public%2Flead-avatars%2Fv1%2F";
    private static final int LIMIT = 32 * 1024;
    private static final ExecutorService DOWNLOADS = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static LeadIcons shared;

    public static int indexOf(String id) {
        if (id == null || id.length() != 5 || !id.startsWith("sd-")) return -1;
        char a = id.charAt(3), b = id.charAt(4);
        if (a < '0' || a > '2' || b < '0' || b > '9') return -1;
        int number = (a - '0') * 10 + b - '0';
        return number >= 1 && number <= COUNT ? number - 1 : -1;
    }

    public static int resolve(String leadId, String avatarId) {
        if (leadId == null || leadId.isBlank()) return -1;
        int explicit = indexOf(avatarId);
        return explicit >= 0 ? explicit : Math.floorMod(leadId.hashCode(), COUNT);
    }

    public static synchronized LeadIcons get(Context context) {
        if (shared == null) shared = new LeadIcons(context.getApplicationContext());
        return shared;
    }

    private final File cacheDir;
    private final Icon[] icons = new Icon[COUNT];

    /** A release pins a verified Firebase catalog. The associated PNGs are fetched only on first use. */
    LeadIcons(Context context) {
        cacheDir = new File(context.getCacheDir(), "lead-icons-v1");
        try {
            byte[] json = SalesDroneApi.readLimited(context.getResources().openRawResource(R.raw.lead_avatar_catalog), LIMIT);
            JSONObject catalog = new JSONObject(new String(json, StandardCharsets.UTF_8));
            JSONArray entries = catalog.getJSONArray("avatars");
            if (catalog.getInt("catalogVersion") != 1 || catalog.getInt("schemaVersion") != 1
                    || entries.length() != COUNT) throw new JSONException("Unexpected catalog");
            Bitmap sheet = BitmapFactory.decodeResource(context.getResources(), R.drawable.lead_avatar_previews);
            for (int i = 0; i < COUNT; i++) {
                JSONObject entry = entries.getJSONObject(i);
                String id = entry.getString("id"), url = entry.getString("url");
                String prefix = ROOT + id + ".png?alt=media&token=";
                if (indexOf(id) != i || !url.startsWith(prefix) || !url.substring(prefix.length()).matches("[0-9a-f-]{36}"))
                    throw new JSONException("Invalid icon");
                icons[i] = new Icon(entry, Bitmap.createBitmap(sheet, (i % 5) * 64, (i / 5) * 64, 64, 64));
            }
        } catch (IOException | JSONException invalid) {
            throw new IllegalStateException("Malformed bundled SalesDrone icon catalog", invalid);
        }
    }

    public String id(int index) { return icons[index].id; }
    public String label(int index) { return icons[index].label; }

    /** Called on the UI thread. Show a small local vector export immediately, even on first offline use. */
    public Bitmap load(int index, Consumer<Bitmap> listener) {
        Icon icon = icons[index];
        if (!icon.ready && SystemClock.elapsedRealtime() >= icon.retryAfter) {
            icon.listeners.add(listener);
            if (icon.listeners.size() == 1) {
                DOWNLOADS.execute(() -> {
                    Bitmap fetched = icon.read(cacheDir);
                    MAIN.post(() -> icon.finish(fetched));
                });
            }
        }
        return icon.bitmap;
    }

    private static final class Icon {
        final String id, label, checksum;
        final URL url;
        final List<Consumer<Bitmap>> listeners = new ArrayList<>();
        Bitmap bitmap;
        boolean ready;
        long retryAfter;

        Icon(JSONObject entry, Bitmap preview) throws JSONException, IOException {
            id = entry.getString("id");
            label = entry.getString("label");
            url = new URL(entry.getString("url"));
            checksum = entry.getString("sha256");
            if (!checksum.matches("[a-f0-9]{64}")) throw new JSONException("Invalid icon checksum");
            bitmap = preview;
        }

        void finish(Bitmap fetched) {
            if (fetched == null) retryAfter = SystemClock.elapsedRealtime() + 60_000;
            else {
                bitmap = fetched;
                ready = true;
                for (Consumer<Bitmap> consumer : listeners) consumer.accept(bitmap);
            }
            listeners.clear();
        }

        Bitmap read(File dir) {
            File file = new File(dir, id + ".png");
            try {
                if (file.isFile()) {
                    Bitmap image = verified(SalesDroneApi.readLimited(new FileInputStream(file), LIMIT), checksum);
                    if (image != null) return image;
                }
            } catch (IOException ignored) {
                // The OS can evict a cache entry between checking and opening it.
            }
            try {
                HttpURLConnection request = (HttpURLConnection) url.openConnection();
                byte[] png;
                try {
                    request.setInstanceFollowRedirects(false);
                    request.setConnectTimeout(4000);
                    request.setReadTimeout(5000);
                    if (request.getResponseCode() != 200 || request.getContentLengthLong() > LIMIT
                            || !"image/png".equalsIgnoreCase(request.getContentType())) return null;
                    png = SalesDroneApi.readLimited(request.getInputStream(), LIMIT);
                } finally {
                    request.disconnect();
                }
                Bitmap image = verified(png, checksum);
                if (image != null) {
                    try {
                        Files.createDirectories(dir.toPath());
                        Files.write(file.toPath(), png);
                    } catch (IOException ignored) {
                        // Low storage should not prevent the in-memory image from being used.
                    }
                }
                return image;
            } catch (IOException | SecurityException unavailable) {
                return null;
            }
        }
    }

    static Bitmap verified(byte[] png, String sha256) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(png);
            if (sha256.length() != hash.length * 2) return null;
            for (int i = 0; i < hash.length; i++) {
                int value = hash[i] & 255;
                if (Character.forDigit(value >>> 4, 16) != sha256.charAt(i * 2)
                        || Character.forDigit(value & 15, 16) != sha256.charAt(i * 2 + 1)) return null;
            }
            Bitmap image = BitmapFactory.decodeByteArray(png, 0, png.length);
            return image != null && image.getWidth() == 256 && image.getHeight() == 256 ? image : null;
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
