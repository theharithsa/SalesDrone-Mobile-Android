package com.salesdrone.app.data;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Color;
import java.io.ByteArrayOutputStream;
import org.junit.Test;

public class GoogleProfilePhotoTest {
    @Test public void acceptsOnlySecureGoogleImageHosts() {
        assertNotNull(GoogleProfilePhoto.trusted("https://lh3.googleusercontent.com/a/photo=s96-c"));
        assertNotNull(GoogleProfilePhoto.trusted("https://lh4.googleusercontent.com:443/a/photo"));
        for (String url : new String[]{"", "http://lh3.googleusercontent.com/a",
                "https://lh3.googleusercontent.com.other.test/a", "https://othergoogleusercontent.com/a",
                "https://other.test@lh3.googleusercontent.com/a", "https://lh3.googleusercontent.com:8080/a",
                "file:///private/photo.jpg", "https://bad host.googleusercontent.com/a"}) {
            assertNull(url, GoogleProfilePhoto.trusted(url));
        }
    }

    @Test public void largePhotosAreDecodedAtAvatarSize() throws Exception {
        Bitmap original = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888);
        original.eraseColor(Color.BLUE);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(original.compress(Bitmap.CompressFormat.PNG, 100, bytes));
        Bitmap photo = GoogleProfilePhoto.decode(bytes.toByteArray());
        assertEquals(256, photo.getWidth());
        assertEquals(128, photo.getHeight());
    }
}
