package com.primo.downloader;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.UiModeManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;

public class MainActivity extends Activity {
    private WebView web;
    private boolean ready;
    private String pendingGo;
    private boolean pendingDownloads;
    private long lastBack;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        web.setBackgroundColor(0xFF0B0F17);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) {
                ready = true;
                if (pendingGo != null) { go(pendingGo); pendingGo = null; }
                if (pendingDownloads) { emit("showDownloads", "null"); pendingDownloads = false; }
            }
        });
        web.addJavascriptInterface(new Bridge(), "Primo");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
        web.requestFocus();
        Downloads.listener = () -> emit("jobs", Downloads.jobsJson().toString());
        handleIntent(getIntent());
        Updater.check(this, false);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handleIntent(i);
    }

    private void handleIntent(Intent i) {
        if (i == null) return;
        String value = null;
        if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) {
            Uri u = i.getData();
            String path = u.getPath() == null ? "" : u.getPath().replace("/", "");
            value = Net.isCode(path) ? path : null;
        } else if (Intent.ACTION_SEND.equals(i.getAction())) {
            value = i.getStringExtra(Intent.EXTRA_TEXT);
            if (value != null) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("https?://\\S+").matcher(value);
                if (m.find()) value = m.group();
            }
        }
        if (i.getBooleanExtra("showDownloads", false)) {
            if (ready) emit("showDownloads", "null"); else pendingDownloads = true;
        }
        if (value != null) {
            if (ready) go(value); else pendingGo = value;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        Downloads.front = new java.lang.ref.WeakReference<>(this);
        Downloads.listener = () -> emit("jobs", Downloads.jobsJson().toString());
        if (ready) emit("resume", "null");
    }

    static boolean isTv(Context c) {
        UiModeManager m = (UiModeManager) c.getSystemService(UI_MODE_SERVICE);
        return (m != null && m.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION)
                || !c.getPackageManager().hasSystemFeature("android.hardware.touchscreen");
    }

    void emit(String event, String json) {
        if (web == null) return;
        String js = "window.onNative&&window.onNative(" + JSONObject.quote(event) + "," + json + ")";
        runOnUiThread(() -> web.evaluateJavascript(js, null));
    }

    private void status(String msg) {
        emit("status", JSONObject.quote(msg));
    }

    /** A code or a link was entered: look it up, then download it or open it in the browser. */
    void go(String input) {
        final String in = input == null ? "" : input.trim();
        new Thread(() -> {
            try {
                String url, title = "";
                if (Net.isCode(in)) {
                    status("Looking up code " + in + "…");
                    JSONObject r = Net.resolve(in);
                    url = r.optString("url", "");
                    title = r.optString("name", "");
                    if (Net.fixUrl(url) == null) throw new Exception("Code " + in + " has an incomplete link (" + url + "). Make a new code with the full address.");
                    Store.addHistory(this, in, title.isEmpty() ? "Code " + in : title, url);
                } else {
                    url = Net.fixUrl(in);
                    if (url == null) throw new Exception(in.matches("(?i).*\\.(apk|zip|mp4|mkv|exe)/?$") && !in.contains("/")
                            ? "That's just a file name. Enter the full link, starting with https://"
                            : "Enter a number code or a full web address");
                    Store.addHistory(this, url, "", url);
                }
                status("Connecting…");
                Net.Probe p = Net.looksLikeFile(url, null) ? null : Net.probe(url);
                if (Net.looksLikeFile(url, null) || Net.looksLikeFile(url, p)) {
                    String target = p != null ? p.finalUrl : url;
                    Downloads.start(this, target, title, p == null ? null : p.disposition,
                            p == null ? null : p.type.split(";")[0], null);
                    emit("showDownloads", "null");
                    status("");
                } else {
                    status("");
                    openBrowser(p != null && p.finalUrl != null ? p.finalUrl : url);
                }
            } catch (Exception e) {
                emit("error", JSONObject.quote(e.getMessage() == null ? "Something went wrong" : e.getMessage()));
            }
        }).start();
    }

    void openBrowser(String url) {
        runOnUiThread(() -> startActivity(new Intent(this, BrowserActivity.class).putExtra("url", url)));
    }

    @Override public void onBackPressed() {
        web.evaluateJavascript("window.onBack?window.onBack():false", v -> {
            if ("true".equals(v)) return;
            long now = System.currentTimeMillis();
            if (now - lastBack < 2500) { finish(); return; }
            lastBack = now;
            Toast.makeText(this, "Press Back again to exit", Toast.LENGTH_SHORT).show();
        });
    }

    @Override protected void onDestroy() {
        if (Downloads.listener != null) Downloads.listener = null;
        if (web != null) web.destroy();
        super.onDestroy();
    }

    private final class Bridge {
        @JavascriptInterface public void go(String v) { MainActivity.this.go(v); }
        @JavascriptInterface public void openBrowser(String v) {
            String u = Net.fixUrl(v);
            MainActivity.this.openBrowser(u == null ? Store.homePage(MainActivity.this) : u);
        }
        @JavascriptInterface public boolean isTv() { return MainActivity.isTv(MainActivity.this); }
        @JavascriptInterface public String version() { return BuildConfig.VERSION_NAME + " (build " + BuildConfig.VERSION_CODE + ")"; }
        @JavascriptInterface public String site() { return BuildConfig.API.replace("https://", ""); }

        @JavascriptInterface public String favs() { return Store.list(MainActivity.this, "favs").toString(); }
        @JavascriptInterface public String history() { return Store.list(MainActivity.this, "history").toString(); }
        @JavascriptInterface public void addFav(String value, String title, String url) { Store.addFav(MainActivity.this, value, title, url); }
        @JavascriptInterface public void removeFav(String value) { Store.remove(MainActivity.this, "favs", value); }
        @JavascriptInterface public void removeHistory(String value) { Store.remove(MainActivity.this, "history", value); }
        @JavascriptInterface public void clearHistory() { Store.clear(MainActivity.this, "history"); }

        @JavascriptInterface public String settings() { return Store.settings(MainActivity.this).toString(); }
        @JavascriptInterface public void set(String k, String v) { Store.set(MainActivity.this, k, v); }

        @JavascriptInterface public String jobs() { return Downloads.jobsJson().toString(); }
        @JavascriptInterface public void cancel(int id) { Downloads.cancel(id); }
        @JavascriptInterface public void dismiss(int id) { Downloads.dismiss(id); }
        @JavascriptInterface public String files() { return Downloads.files(MainActivity.this).toString(); }
        @JavascriptInterface public String freeSpace() { return String.valueOf(Downloads.freeSpace(MainActivity.this)); }
        @JavascriptInterface public void install(String name) {
            File f = Downloads.file(MainActivity.this, name);
            runOnUiThread(() -> Downloads.install(MainActivity.this, f));
        }
        @JavascriptInterface public boolean delete(String name) { return Downloads.delete(MainActivity.this, name); }
        @JavascriptInterface public void checkUpdate() { runOnUiThread(() -> Updater.check(MainActivity.this, true)); }
        @JavascriptInterface public void exit() { runOnUiThread(MainActivity.this::finish); }
    }
}
