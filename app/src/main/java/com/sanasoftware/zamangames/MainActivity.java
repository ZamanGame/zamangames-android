package com.sanasoftware.zamangames;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** Local WebView shell. Loads only our own packaged UI; every other address is refused. */
public class MainActivity extends Activity {
    static final int REQ_PICK_FOLDER = 4101;
    private WebView web;
    private Bridge bridge;
    /** True when the app was opened by tapping the update notification: the page opens the update box once loaded. */
    private boolean openUpdate;
    /** Process start, so startup can be measured from the launcher tap and not from onCreate. */
    private final long startedAt = android.os.Process.getStartUptimeMillis();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ZgLog.init(this); Bridge.confirmPendingUpdate(this);
        new Thread(() -> { try { CoreStore.dropCachedPlayCore(getApplicationContext()); } catch (Throwable ignored) { } }, "zg-cores-clean").start();
        if (!BuildConfig.PLAY) ZgFcm.sync(this);
        ZgUpdateWorker.schedule(this);   // the 6-hourly check that needs no server: it cancels itself when the setting is off
        openUpdate = getIntent() != null && "update".equals(getIntent().getStringExtra("zg_open"));
        if (openUpdate) {
            // Zaman Games: one line so the diagnostics feed can show that tapping the notification really opened the update screen.
            try { ZgLog.w("update", "opened from notification code=" + getIntent().getStringExtra("code")); } catch (Exception ignored) { }
            // opened from the push: that version was just announced, so the open-time check must not repeat it
            try { ZgUpdateNotify.markAnnounced(this, Integer.parseInt(String.valueOf(getIntent().getStringExtra("code")).trim())); } catch (Exception ignored) { }
        }
        // Startup: put the window on screen first, then build the WebView. Creating the first WebView loads the
        // WebView provider (safe-browsing init included) on the UI thread, which has been measured at seconds on
        // real reports; doing it after the first frame means the user sees the app immediately while that runs.
        final android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setBackgroundColor(Color.parseColor("#02183f"));
        box.setOnApplyWindowInsetsListener((v, ins) -> {
            int l, t, r, b;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                l = i.left; t = i.top; r = i.right; b = i.bottom;
            } else {
                l = ins.getSystemWindowInsetLeft(); t = ins.getSystemWindowInsetTop();
                r = ins.getSystemWindowInsetRight(); b = ins.getSystemWindowInsetBottom();
            }
            v.setPadding(l, t, r, b);
            return Build.VERSION.SDK_INT >= 30 ? WindowInsets.CONSUMED : ins.consumeSystemWindowInsets();
        });
        setContentView(box);
        box.requestApplyInsets();
        // The measurement the startup work is judged by: process start -> the first frame the user can see.
        // The WebView is built on the *following* frame, so the window with its background is already drawn when the
        // provider loads; posting it on this frame would run before the draw and delay exactly what we measure.
        android.view.Choreographer.getInstance().postFrameCallback(f -> {
            try { ZgLog.w("startup", "firstframe_ms=" + (android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis())); } catch (Throwable ignored) { }
            android.view.Choreographer.getInstance().postFrameCallback(f2 -> { try { buildWeb(box); } catch (Throwable t) { ZgLog.w("startup", "webview build failed " + t.getClass().getSimpleName()); } });
        });
        // Android 13+ does not call onBackPressed once the app targets 35: use the back callback.
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
        }
    }

    /** Builds the WebView shell. Runs after the first frame so the window is already visible while it loads. */
    private void buildWeb(android.widget.FrameLayout box) {
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#02183f"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);                  // only for file:///android_asset
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String path = u.getPath() == null ? "" : u.getPath();
                boolean ours = "file".equals(u.getScheme()) && (u.getHost() == null || u.getHost().isEmpty())
                        && path.startsWith("/android_asset/www/") && !path.contains("..");
                return !ours;
            }
            @Override public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail d) {
                ZgLog.w("web", "render process gone", null);
                recreate();
                return true;
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (!openUpdate) return;
                openUpdate = false;
                web.post(() -> { try { web.evaluateJavascript("window.zgOpenUpdate&&window.zgOpenUpdate()", null); } catch (Exception ignored) { } });
            }
        });
        bridge = new Bridge(this, web);
        web.addJavascriptInterface(bridge, "ZamanAndroid");
        { Uri ru = getIntent() == null ? null : getIntent().getData(); if (ru != null && "com.sanasoftware.zamangames".equals(ru.getScheme())) web.post(() -> bridge.onGoogleRedirect(ru)); }
        box.addView(web, new android.widget.FrameLayout.LayoutParams(-1, -1));
        web.loadUrl("file:///android_asset/www/index.html");
        try { ZgLog.w("startup", "webview_ready_ms=" + (android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis())); } catch (Throwable ignored) { }
    }

    /** True once when the app was opened from the update notification. */
    boolean takeOpenUpdate() { boolean b = openUpdate; openUpdate = false; return b; }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && "update".equals(intent.getStringExtra("zg_open"))) {
            openUpdate = true;
            try { ZgLog.w("update", "opened from notification code=" + intent.getStringExtra("code")); } catch (Exception ignored) { }
            if (web != null) web.post(() -> { try { web.evaluateJavascript("window.zgOpenUpdate&&window.zgOpenUpdate()", null); } catch (Exception ignored) { } });
        }
        Uri u = intent == null ? null : intent.getData();
        if (u != null && "com.sanasoftware.zamangames".equals(u.getScheme()) && bridge != null) bridge.onGoogleRedirect(u);
    }

    private long lastPushSync = 0;

    @Override
    protected void onResume() {
        super.onResume();
        // the topic subscription is not readable from the system, so re-assert it when the app comes back
        try { long now = System.currentTimeMillis(); if (now - lastPushSync > 3600_000L) { lastPushSync = now; if (!BuildConfig.PLAY) ZgFcm.sync(this); } } catch (Throwable ignored) { }
        try { if (web != null) web.evaluateJavascript("window.zgResume&&window.zgResume()", null); } catch (Exception ignored) { }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == Bridge.REQ_LEGACY_STORAGE && web != null) web.post(() -> web.evaluateJavascript("window.zgAutoCheck&&window.zgAutoCheck()", null));
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK_FOLDER) {
            Uri tree = (res == RESULT_OK && data != null) ? data.getData() : null;
            if (bridge != null) bridge.onFolderPicked(tree);
        } else if (req == Bridge.REQ_VOICE) {
            bridge.onVoiceResult(res, data);
        } else if (req == GoogleSync.REQ_GOOGLE) {
            bridge.onGoogleResult(res, data);
        }
    }

    /** Asks the page to close an open panel first. If nothing was open, leave the app. */
    private void handleBack() {
        // Leave the app only when the page says "nothing is open" (false). If the page did not answer (null: busy, reloading, or an error), stay.
        if (web == null) { finish(); return; }   // the page is not built yet, so there is nothing open to close
        web.evaluateJavascript("window.zgBack?window.zgBack():false", value -> {
            ZgLog.w("back", "page answered " + value);
            if ("false".equals(value)) finish();
        });
    }

    @Override
    public void onBackPressed() {
        if (Build.VERSION.SDK_INT >= 33) { super.onBackPressed(); return; }
        handleBack();
    }
}
