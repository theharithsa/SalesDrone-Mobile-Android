package com.salesdrone.app.data;

import android.graphics.Bitmap;
import android.graphics.ImageDecoder;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.Locale;

/** Public Google photos are fetched without CRM authorization headers or a disk cache. */
final class GoogleProfilePhoto {
    private static final int MAX_BYTES = 1024 * 1024;

    static URL trusted(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            URI uri = URI.create(value);
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
                    || !host.toLowerCase(Locale.ROOT).endsWith(".googleusercontent.com")
                    || uri.getUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)) return null;
            return uri.toURL();
        } catch (IllegalArgumentException | IOException invalid) {
            return null;
        }
    }

    static Bitmap fetch(URL url) {
        try {
            for (int redirects = 0; url != null && redirects <= 2; redirects++) {
                HttpURLConnection connection = (HttpURLConnection) url.openConnection();
                try {
                    connection.setInstanceFollowRedirects(false);
                    connection.setUseCaches(false);
                    connection.setConnectTimeout(5000);
                    connection.setReadTimeout(5000);
                    int status = connection.getResponseCode();
                    if (status >= 300 && status < 400) {
                        url = trusted(connection.getHeaderField("Location"));
                        continue;
                    }
                    if (status != 200 || connection.getContentLengthLong() > MAX_BYTES) return null;
                    return decode(SalesDroneApi.readLimited(connection.getInputStream(), MAX_BYTES));
                } finally {
                    connection.disconnect();
                }
            }
        } catch (IOException | IllegalArgumentException | SecurityException ignored) {
            // The account remains usable with initials if the photo is offline or unavailable.
        }
        return null;
    }

    static Bitmap decode(byte[] data) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data)), (decoder, info, source) -> {
            int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
            if (longest > 256) decoder.setTargetSampleSize((longest + 255) / 256);
        });
    }
}
