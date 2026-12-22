package com.adebastudio.belowthedead;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.ApplicationInfo;
import android.content.res.AssetManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.widget.Toast;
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
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;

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

    // Google's official TEST ad units. Replace both with your own AdMob ad unit ids (and the app id in AndroidManifest.xml) only when your AdMob account is approved.
    private static final String AD_REWARDED = "ca-app-pub-3940256099942544/5224354917";
    private static final String AD_INTERSTITIAL = "ca-app-pub-3940256099942544/1033173712";

    private volatile RewardedAd rewarded;
    private volatile InterstitialAd interstitial;
    private volatile boolean adsReady, loadingRewarded, loadingInterstitial;
    private volatile ConsentInformation consent;
    private final AtomicBoolean adsStarted = new AtomicBoolean(false);
    private boolean clearCacheOnStart;

    private WebView web;
    private FrameLayout root;
    private AlertDialog leaveDialog;

    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        // After every install / update: forget the WebView's HTTP cache so no old game file can survive (saved progress is NOT touched).
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            SharedPreferences sp = getSharedPreferences("btd_app", MODE_PRIVATE);
            String key = String.valueOf(pi.lastUpdateTime);
            if (!key.equals(sp.getString("assetsKey", ""))) {
                clearCacheOnStart = true;
                sp.edit().putString("assetsKey", key).apply();
            }
        } catch (Exception ignored) {
        }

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

        setupConsentAndAds();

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
        // Long-press is blocked on the game (no selection pop-ups) but allowed in text boxes, so a save code can be pasted.
        web.setOnLongClickListener(v -> {
            WebView.HitTestResult h = web.getHitTestResult();
            return h == null || h.getType() != WebView.HitTestResult.EDIT_TEXT_TYPE;
        });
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
        web.addJavascriptInterface(new NativeBridge(), "BTDNative");   // copy, save picture/video/text file, share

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

        if (clearCacheOnStart) {
            web.clearCache(true);
            clearCacheOnStart = false;
        }
        web.loadUrl(START_URL);
    }

    // ---------------------------------------------------------------- ads (Google AdMob) and consent (Google UMP)

    /** Consent first (asked only where the law requires it), then ads. Offline or refused: no ads, the game is unaffected. */
    private void setupConsentAndAds() {
        try {
            consent = UserMessagingPlatform.getConsentInformation(this);
            ConsentRequestParameters params = new ConsentRequestParameters.Builder().build();
            consent.requestConsentInfoUpdate(this, params,
                    () -> UserMessagingPlatform.loadAndShowConsentFormIfRequired(this, formError -> afterPrivacyChange()),
                    requestError -> startAds());
        } catch (Throwable ignored) {
        }
        startAds();   // consent already given in an earlier session: start at once
    }

    /** Consent is checked again before every ad load and every ad show. */
    private boolean consentOk() {
        try {
            ConsentInformation c = consent;
            return c != null && c.canRequestAds();
        } catch (Throwable t) {
            return false;
        }
    }

    /** After the player changes the ad privacy choices: drop ads loaded under the old choice; load again only if allowed. */
    private void afterPrivacyChange() {
        rewarded = null;
        interstitial = null;
        if (!consentOk()) return;
        if (adsReady) {
            loadRewarded();
            loadInterstitial();
        } else startAds();
    }

    private void startAds() {
        if (!consentOk() || adsStarted.getAndSet(true)) return;
        new Thread(() -> {
            try {
                MobileAds.initialize(this, status -> runOnUiThread(() -> {
                    adsReady = true;
                    loadRewarded();
                    loadInterstitial();
                }));
            } catch (Throwable ignored) {
            }
        }).start();
    }

    private void loadRewarded() {
        if (!adsReady || !consentOk() || rewarded != null || loadingRewarded || isFinishing()) return;
        loadingRewarded = true;
        RewardedAd.load(this, AD_REWARDED, new AdRequest.Builder().build(), new RewardedAdLoadCallback() {
            @Override
            public void onAdLoaded(RewardedAd ad) {
                rewarded = ad;
                loadingRewarded = false;
            }

            @Override
            public void onAdFailedToLoad(LoadAdError error) {
                rewarded = null;
                loadingRewarded = false;   // tried again the next time the player asks for an ad
            }
        });
    }

    private void loadInterstitial() {
        if (!adsReady || !consentOk() || interstitial != null || loadingInterstitial || isFinishing()) return;
        loadingInterstitial = true;
        InterstitialAd.load(this, AD_INTERSTITIAL, new AdRequest.Builder().build(), new InterstitialAdLoadCallback() {
            @Override
            public void onAdLoaded(InterstitialAd ad) {
                interstitial = ad;
                loadingInterstitial = false;
            }

            @Override
            public void onAdFailedToLoad(LoadAdError error) {
                interstitial = null;
                loadingInterstitial = false;
            }
        });
    }

    /** Tells the game how the rewarded ad ended: "reward" (watched), "closed" (closed early) or "noad". */
    private void adResult(String r) {
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript("window.__btdAd&&window.__btdAd('" + r + "')", null);
        });
    }

    // ---------------------------------------------------------------- copy / save / share (WebView cannot do these itself)

    public final class NativeBridge {
        private File part;
        private String partName = "file", partMime = "application/octet-stream";

        /** Returns false at once if no ad is ready (the game then says "no ad right now"). */
        @JavascriptInterface
        public boolean showRewarded() {
            if (!consentOk()) return false;
            final RewardedAd ad = rewarded;
            if (ad == null) {
                runOnUiThread(MainActivity.this::loadRewarded);
                return false;
            }
            rewarded = null;
            runOnUiThread(() -> {
                final boolean[] earned = {false};
                ad.setFullScreenContentCallback(new FullScreenContentCallback() {
                    @Override
                    public void onAdDismissedFullScreenContent() {
                        adResult(earned[0] ? "reward" : "closed");
                        loadRewarded();
                    }

                    @Override
                    public void onAdFailedToShowFullScreenContent(AdError error) {
                        adResult("noad");
                        loadRewarded();
                    }
                });
                try {
                    ad.show(MainActivity.this, item -> earned[0] = true);
                } catch (Throwable t) {
                    adResult("noad");
                    loadRewarded();
                }
            });
            return true;
        }

        @JavascriptInterface
        public boolean showInterstitial() {
            if (!consentOk()) return false;
            final InterstitialAd ad = interstitial;
            if (ad == null) {
                runOnUiThread(MainActivity.this::loadInterstitial);
                return false;
            }
            interstitial = null;
            runOnUiThread(() -> {
                ad.setFullScreenContentCallback(new FullScreenContentCallback() {
                    @Override
                    public void onAdDismissedFullScreenContent() {
                        loadInterstitial();
                    }

                    @Override
                    public void onAdFailedToShowFullScreenContent(AdError error) {
                        loadInterstitial();
                    }
                });
                try {
                    ad.show(MainActivity.this);
                } catch (Throwable t) {
                    loadInterstitial();
                }
            });
            return true;
        }

        @JavascriptInterface
        public boolean privacyOptionsRequired() {
            ConsentInformation c = consent;
            return c != null && c.getPrivacyOptionsRequirementStatus() == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED;
        }

        @JavascriptInterface
        public void showPrivacyOptions() {
            runOnUiThread(() -> {
                try {
                    UserMessagingPlatform.showPrivacyOptionsForm(MainActivity.this, formError -> afterPrivacyChange());
                } catch (Throwable ignored) {
                }
            });
        }

        @JavascriptInterface
        @SuppressWarnings("deprecation")
        public void vibrate(String pattern) {
            // Short haptic buzzes from the game ("45" or "60,40,90" = on, off, on in ms). WebView ignores navigator.vibrate.
            try {
                String[] parts = pattern == null ? new String[0] : pattern.split(",");
                if (parts.length == 0 || parts.length > 8) return;
                long[] ms = new long[parts.length];
                for (int i = 0; i < parts.length; i++) ms[i] = Math.max(0L, Math.min(400L, Math.round(Double.parseDouble(parts[i].trim()))));
                android.os.Vibrator v;
                if (Build.VERSION.SDK_INT >= 31) {
                    android.os.VibratorManager vm = (android.os.VibratorManager) MainActivity.this.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                    v = vm == null ? null : vm.getDefaultVibrator();
                } else {
                    v = (android.os.Vibrator) MainActivity.this.getSystemService(Context.VIBRATOR_SERVICE);
                }
                if (v == null || !v.hasVibrator()) return;
                long[] timings = new long[ms.length + 1];
                timings[0] = 0L;
                System.arraycopy(ms, 0, timings, 1, ms.length);
                if (Build.VERSION.SDK_INT >= 26) {
                    if (ms.length == 1) v.vibrate(android.os.VibrationEffect.createOneShot(Math.max(1L, ms[0]), android.os.VibrationEffect.DEFAULT_AMPLITUDE));
                    else v.vibrate(android.os.VibrationEffect.createWaveform(timings, -1));
                } else {
                    if (ms.length == 1) v.vibrate(ms[0]);
                    else v.vibrate(timings, -1);
                }
            } catch (Throwable ignored) {
            }
        }

        @JavascriptInterface
        public void copy(String text) {
            runOnUiThread(() -> {
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Below the Dead", text));
                } catch (Exception ignored) {
                }
            });
        }

        @JavascriptInterface
        public synchronized void fileBegin(String name, String mime) {
            partName = cleanName(name);
            partMime = (mime == null || mime.isEmpty()) ? "application/octet-stream" : mime;
            File dir = new File(getCacheDir(), FilesProvider.DIR);
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) {   // keep the share folder small
                if (System.currentTimeMillis() - f.lastModified() > 3600_000L) //noinspection ResultOfMethodCallIgnored
                    f.delete();
            }
            part = new File(dir, partName);
            //noinspection ResultOfMethodCallIgnored
            part.delete();
        }

        @JavascriptInterface
        public synchronized void fileChunk(String b64) throws java.io.IOException {
            if (part == null) return;
            byte[] data = Base64.decode(b64, Base64.DEFAULT);
            try (FileOutputStream out = new FileOutputStream(part, true)) {
                out.write(data);
            }
        }

        /** share=true: Android share sheet. share=false: save to the gallery (pictures, videos) or Downloads (text). */
        @JavascriptInterface
        public synchronized String fileEnd(boolean share) {
            File f = part;
            part = null;
            if (f == null || !f.exists()) return "error";
            try {
                if (share || Build.VERSION.SDK_INT < 29) {
                    shareFile(f, partMime);       // Android 9 and older: no storage permission needed this way
                    return "shared";
                }
                String where = saveToMediaStore(f, partName, partMime);
                final String msg = "Saved in " + where;
                runOnUiThread(() -> Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show());
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                return "saved:" + where;
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Could not save the file", Toast.LENGTH_LONG).show());
                return "error";
            }
        }
    }

    private static String cleanName(String n) {
        if (n == null) n = "";
        n = n.replaceAll("[^A-Za-z0-9._-]", "_");
        if (n.isEmpty() || n.startsWith(".")) n = "below-the-dead-" + System.currentTimeMillis();
        return n.length() > 80 ? n.substring(n.length() - 80) : n;
    }

    private void shareFile(File f, String mime) {
        Uri uri = new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT)
                .authority(FilesProvider.AUTHORITY).appendPath(f.getName()).build();
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(mime);
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.setClipData(ClipData.newRawUri(f.getName(), uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(send, "Below the Dead");
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        runOnUiThread(() -> {
            try {
                startActivity(chooser);
            } catch (Exception ignored) {
            }
        });
    }

    @SuppressLint("InlinedApi")
    private String saveToMediaStore(File f, String name, String mime) throws java.io.IOException {
        Uri collection;
        String folder;
        if (mime.startsWith("image/")) {
            collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            folder = "Pictures/Below the Dead";
        } else if (mime.startsWith("video/")) {
            collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            folder = "Movies/Below the Dead";
        } else {
            collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            folder = "Download/Below the Dead";
        }
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, folder);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        ContentResolver cr = getContentResolver();
        Uri item = cr.insert(collection, v);
        if (item == null) throw new java.io.IOException("insert failed");
        try (OutputStream out = cr.openOutputStream(item); InputStream in = new FileInputStream(f)) {
            if (out == null) throw new java.io.IOException("no stream");
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        } catch (java.io.IOException e) {
            cr.delete(item, null, null);
            throw e;
        }
        v.clear();
        v.put(MediaStore.MediaColumns.IS_PENDING, 0);
        cr.update(item, v, null, null);
        return folder;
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
