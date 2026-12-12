package com.salesdrone.app.preview;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.window.OnBackInvokedDispatcher;

/** Offline host for the interactive SalesDrone design review. */
public final class PreviewActivity extends Activity {
    private static final String START_PAGE = "file:///android_asset/preview/index.html";
    private WebView preview;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preview = new WebView(this);
        preview.setBackgroundColor(Color.rgb(246, 245, 240));
        preview.getSettings().setJavaScriptEnabled(true);
        preview.getSettings().setDomStorageEnabled(true);
        preview.getSettings().setAllowFileAccess(false);
        preview.getSettings().setAllowContentAccess(false);
        preview.getSettings().setBlockNetworkLoads(true);
        preview.addJavascriptInterface(new SystemBars(), "AndroidPreview");
        preview.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri destination = request.getUrl().buildUpon().fragment(null).build();
                return !START_PAGE.equals(destination.toString());
            }
        });

        setContentView(preview);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            preview.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                // Keep the system bars and keyboard outside the WebView's viewport.
                ViewGroup.MarginLayoutParams layout =
                        (ViewGroup.MarginLayoutParams) view.getLayoutParams();
                if (layout.leftMargin != safe.left || layout.topMargin != safe.top
                        || layout.rightMargin != safe.right || layout.bottomMargin != safe.bottom) {
                    layout.setMargins(safe.left, safe.top, safe.right, safe.bottom);
                    view.setLayoutParams(layout);
                }
                return WindowInsets.CONSUMED;
            });
            preview.requestApplyInsets();
        }

        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::navigateBack);
        }
        applyAppearance(false);
        preview.loadUrl(START_PAGE);
    }

    private final class SystemBars {
        @JavascriptInterface
        public void setDarkMode(boolean dark) {
            runOnUiThread(() -> applyAppearance(dark));
        }
    }

    private void applyAppearance(boolean dark) {
        int color = dark ? Color.rgb(18, 27, 39) : Color.rgb(246, 245, 240);
        getWindow().setBackgroundDrawable(new ColorDrawable(color));
        getWindow().setStatusBarColor(color);
        getWindow().setNavigationBarColor(color);
        preview.setBackgroundColor(color);
        if (Build.VERSION.SDK_INT >= 30) {
            int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(dark ? 0 : lightBars, lightBars);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(dark ? 0
                    : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    // Android 13+ uses the OnBackInvokedDispatcher registered in onCreate.
    @SuppressLint("GestureBackNavigation")
    @Override
    public void onBackPressed() {
        navigateBack();
    }

    private void navigateBack() {
        preview.evaluateJavascript("typeof window.previewBack === 'function' && window.previewBack()", handled -> {
            if (!"true".equals(handled)) finish();
        });
    }
}
