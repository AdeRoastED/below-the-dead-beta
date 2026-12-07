package com.adebastudio.belowthedead;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.res.AssetManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.window.OnBackInvokedDispatcher;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Below the Dead: native shell around the game.
 *
 * - The game files live in assets/ and are served from one fixed https origin (HOST). Because the origin never
 *   changes, the game's saved progress (localStorage) survives app updates.
 * - "?app=1" is the game's own switch for "running as an installed app": it hides the browser install instructions.
 * - Fullscreen sensor-landscape, immersive bars, Android back button and pause/resume are handled here.
 */
public class MainActivity extends Activity {

    private static final String HOST = "appassets.androidplatform.net";
    private static final String START_URL = "https://" + HOST + "/index.html?app=1";

    /** The game is fully bundled, so its service worker (browser offline cache) is not needed and could only serve stale files. */
    private static final String NO_SERVICE_WORKER = "try{delete Navigator.prototype.serviceWorker;}catch(e){}";

    /**
     * Back button: 1) during a run, pause it (the game's own pause screen);
     * 2) on a menu screen, press the visible "back" button of that screen;
     * 3) otherwise report "idle" and the app asks "Leave the game?".
     */
    private static final String BACK_JS =
            "(function(){try{"
                    + "if(typeof G!=='undefined'&&G.state==='play'&&typeof pauseGame==='function'){pauseGame();return 'handled';}"
                    + "var vis=function(e){var r=e.getBoundingClientRect();var c=getComputedStyle(e);"
                    + "return r.width>0&&r.height>0&&c.visibility!=='hidden'&&c.display!=='none';};"
                    + "var b=[].slice.call(document.querySelectorAll('button')).filter(function(e){"
                    + "return !e.disabled&&vis(e)&&/^\\s*◀/.test(e.textContent||'');});"
                    + "if(b.length){b[b.length-1].click();return 'handled';}"
                    + "}catch(e){}return 'idle';})()";

    private WebView web;
    private FrameLayout root;
    private AlertDialog leaveDialog;

    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        // Keep the game out of the camera notch / rounded corners: pad by the display-cutout safe area (black margin).
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int l = 0, t = 0, r = 0, bt = 0;
            if (Build.VERSION.SDK_INT >= 28) {
                android.view.DisplayCutout dc = insets.getDisplayCutout();
                if (dc != null) {
                    l = dc.getSafeInsetLeft(); t = dc.getSafeInsetTop();
                    r = dc.getSafeInsetRight(); bt = dc.getSafeInsetBottom();
                }
            }
            v.setPadding(l, t, r, bt);
            return insets;
        });
        setContentView(root);
        createWebView();
        hideSystemBars();

        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    private void createWebView() {
        // WebView debugging only in the debug APK; always off in the release APK / AAB.
        WebView.setWebContentsDebuggingEnabled((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0);

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setHapticFeedbackEnabled(false);
        web.setOnLongClickListener(v -> true);
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);             // localStorage = the saved game
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setTextZoom(100);                       // phone font size must not rescale the game's layout
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        // If a service worker is ever registered anyway, make it read the same bundled files.
        try {
            ServiceWorkerController.getInstance().setServiceWorkerClient(new ServiceWorkerClient() {
                @Override
                public WebResourceResponse shouldInterceptRequest(WebResourceRequest request) {
                    return HOST.equals(request.getUrl().getHost()) ? serveAsset(request.getUrl()) : null;
                }
            });
        } catch (Throwable ignored) {
        }

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                return HOST.equals(u.getHost()) ? serveAsset(u) : null;   // anything else (fonts) goes to the network
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if (HOST.equals(u.getHost())) return false;
                openExternal(u);        // TikTok / Instagram etc. open in the phone's browser, never inside the game
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                view.evaluateJavascript(NO_SERVICE_WORKER, null);
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                // The WebView process died (e.g. low memory): rebuild the view. Saved progress is on disk.
                if (view == web) {
                    root.removeView(web);
                    web.destroy();
                    createWebView();
                }
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this).setMessage(message)
                        .setPositiveButton(android.R.string.ok, (d, w) -> result.confirm())
                        .setOnCancelListener(d -> result.confirm()).show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this).setMessage(message)
                        .setPositiveButton(android.R.string.ok, (d, w) -> result.confirm())
                        .setNegativeButton(android.R.string.cancel, (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel()).show();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, JsPromptResult result) {
                EditText input = new EditText(MainActivity.this);
                input.setText(defaultValue);
                new AlertDialog.Builder(MainActivity.this).setMessage(message).setView(input)
                        .setPositiveButton(android.R.string.ok, (d, w) -> result.confirm(input.getText().toString()))
                        .setNegativeButton(android.R.string.cancel, (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel()).show();
                return true;
            }
        });

        web.loadUrl(START_URL);
    }

    // ---------------------------------------------------------------- bundled files

    private WebResourceResponse serveAsset(Uri uri) {
        String path = uri.getPath();
        if (path == null || path.equals("/") || path.isEmpty()) path = "/index.html";
        String rel = path.substring(1);
        if (rel.contains("..")) return response404();
        try {
            InputStream in = getAssets().open(rel, AssetManager.ACCESS_STREAMING);
            String mime = mimeOf(rel);
            String enc = (mime.startsWith("text/") || mime.equals("application/json")
                    || mime.equals("application/javascript")) ? "utf-8" : null;
            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "no-cache");
            return new WebResourceResponse(mime, enc, 200, "OK", headers, in);
        } catch (IOException e) {
            return response404();
        }
    }

    private static WebResourceResponse response404() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
    }

    private static String mimeOf(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        String ext = dot < 0 ? "" : n.substring(dot + 1);
        switch (ext) {
            case "html": case "htm": return "text/html";
            case "js": case "mjs": return "application/javascript";
            case "css": return "text/css";
            case "json": case "map": return "application/json";
            case "webmanifest": return "application/manifest+json";
            case "txt": return "text/plain";
            case "webp": return "image/webp";
            case "png": return "image/png";
            case "jpg": case "jpeg": return "image/jpeg";
            case "gif": return "image/gif";
            case "svg": return "image/svg+xml";
            case "ico": return "image/x-icon";
            case "woff2": return "font/woff2";
            case "woff": return "font/woff";
            case "ttf": return "font/ttf";
            case "otf": return "font/otf";
            case "mp3": return "audio/mpeg";
            case "ogg": return "audio/ogg";
            case "wav": return "audio/wav";
            case "mp4": return "video/mp4";
            case "webm": return "video/webm";
            default: return "application/octet-stream";
        }
    }

    private void openExternal(Uri u) {
        String scheme = u.getScheme();
        if (scheme == null) return;
        scheme = scheme.toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https") && !scheme.equals("mailto")) return;   // no intent: / file: tricks
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, u);
            i.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(i);
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- back button

    private void handleBack() {
        if (web == null) return;
        web.evaluateJavascript(BACK_JS, value -> {
            if (value != null && value.contains("handled")) return;
            askLeave();
        });
    }

    private void askLeave() {
        if (isFinishing() || (leaveDialog != null && leaveDialog.isShowing())) return;
        leaveDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.leave_title)
                .setNegativeButton(R.string.leave_stay, null)
                .setPositiveButton(R.string.leave_yes, (d, w) -> finish())
                .show();
    }

    /** Android 12 and older (and any case where the callback above is not used). */
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (Build.VERSION.SDK_INT >= 33) {
            super.onBackPressed();
        } else {
            handleBack();
        }
    }

    // ---------------------------------------------------------------- pause / resume

    @Override
    protected void onPause() {
        super.onPause();
        if (web != null) {
            // Same events the game already listens to: pauses a running level, stops music and ambience.
            web.evaluateJavascript("window.dispatchEvent(new Event('blur'));window.dispatchEvent(new Event('pagehide'));", null);
            web.onPause();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) {
            web.onResume();
            web.evaluateJavascript("window.dispatchEvent(new Event('pageshow'));", null);
        }
        hideSystemBars();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            root.removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    // ---------------------------------------------------------------- fullscreen

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController c = w.getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN);
        }
    }
}
