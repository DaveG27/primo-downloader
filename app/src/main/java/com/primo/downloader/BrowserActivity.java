package com.primo.downloader;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

/** Built-in web browser with a remote-controlled mouse pointer for TVs. */
public class BrowserActivity extends Activity {
    private static final int BG = 0xFF0B0F17, BAR = 0xFF151B2E, ACCENT = 0xFF55B2F2;

    private WebView web;
    private EditText urlBox;
    private Button favBtn, mouseBtn;
    private ProgressBar progress;
    private LinearLayout bar;
    private Pointer pointer;
    private boolean mouse;      // pointer mode on (default on TVs)
    private boolean inBar;      // remote is moving around the top bar
    private float px, py;
    private int repeat;

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private Button barButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        b.setMinWidth(0); b.setMinimumWidth(0);
        b.setPadding(dp(12), 0, dp(12), 0);
        b.setBackground(focusBg());
        b.setOnClickListener(l);
        b.setFocusable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        lp.setMargins(dp(3), 0, dp(3), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private android.graphics.drawable.StateListDrawable focusBg() {
        GradientDrawable on = new GradientDrawable();
        on.setColor(0xFF2A3657); on.setCornerRadius(dp(8)); on.setStroke(dp(2), ACCENT);
        GradientDrawable off = new GradientDrawable();
        off.setColor(0x00000000); off.setCornerRadius(dp(8));
        android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, on);
        s.addState(new int[]{android.R.attr.state_pressed}, on);
        s.addState(new int[]{}, off);
        return s;
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(BAR);
        bar.setPadding(dp(6), dp(5), dp(6), dp(5));

        bar.addView(barButton("✕", v -> finish()));
        bar.addView(barButton("◀", v -> { if (web.canGoBack()) web.goBack(); }));
        bar.addView(barButton("▶", v -> { if (web.canGoForward()) web.goForward(); }));
        bar.addView(barButton("⟳", v -> web.reload()));
        bar.addView(barButton("⌂", v -> web.loadUrl(Store.homePage(this))));

        urlBox = new EditText(this);
        urlBox.setSingleLine(true);
        urlBox.setTextColor(Color.WHITE);
        urlBox.setHintTextColor(0xFF9AA4B2);
        urlBox.setHint("Search or type a web address");
        urlBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        urlBox.setImeOptions(EditorInfo.IME_ACTION_GO);
        urlBox.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        urlBox.setSelectAllOnFocus(true);
        GradientDrawable ub = new GradientDrawable();
        ub.setColor(0xFF0E1322); ub.setCornerRadius(dp(8)); ub.setStroke(dp(1), 0xFF26304A);
        urlBox.setBackground(ub);
        urlBox.setPadding(dp(12), 0, dp(12), 0);
        urlBox.setOnFocusChangeListener((v, has) -> {
            GradientDrawable g = (GradientDrawable) urlBox.getBackground();
            g.setStroke(dp(has ? 2 : 1), has ? ACCENT : 0xFF26304A);
        });
        urlBox.setOnEditorActionListener((v, id, e) -> { openTyped(); return true; });
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        ulp.setMargins(dp(6), 0, dp(6), 0);
        bar.addView(urlBox, ulp);

        favBtn = barButton("☆", v -> toggleFav());
        bar.addView(favBtn);
        bar.addView(barButton("⬇", v -> startActivity(new Intent(this, MainActivity.class).putExtra("showDownloads", true))));
        mouseBtn = barButton("🖱", v -> { setMouse(!mouse); Toast.makeText(this, mouse ? "Pointer on" : "Pointer off", Toast.LENGTH_SHORT).show(); });
        bar.addView(mouseBtn);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        root.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        FrameLayout frame = new FrameLayout(this);
        web = new WebView(this);
        frame.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pointer = new Pointer(this);
        frame.addView(pointer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(frame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSupportMultipleWindows(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String u = r.getUrl().toString();
                if (u.startsWith("http://") || u.startsWith("https://")) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception ignored) { }
                return true;
            }
            @Override public void onPageStarted(WebView v, String url, Bitmap f) {
                if (!urlBox.hasFocus()) urlBox.setText(url);
                progress.setVisibility(View.VISIBLE);
                updateFav();
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (!urlBox.hasFocus()) urlBox.setText(url);
                progress.setVisibility(View.INVISIBLE);
                updateFav();
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) { progress.setProgress(p); }
        });
        web.setDownloadListener((url, ua, cd, mime, len) -> {
            String cookie = CookieManager.getInstance().getCookie(url);
            Downloads.start(this, url, web.getTitle(), cd, mime, cookie);
            Toast.makeText(this, "Downloading…", Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, MainActivity.class).putExtra("showDownloads", true));
        });

        setMouse(MainActivity.isTv(this));
        String start = getIntent().getStringExtra("url");
        web.loadUrl(start == null ? Store.homePage(this) : start);
        web.requestFocus();
    }

    @Override protected void onResume() {
        super.onResume();
        Downloads.front = new java.lang.ref.WeakReference<>(this);
        updateFav();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String u = i.getStringExtra("url");
        if (u != null) web.loadUrl(u);
    }

    private void openTyped() {
        String t = urlBox.getText().toString().trim();
        if (t.isEmpty()) return;
        String u = Net.fixUrl(t);
        if (u == null) u = "https://www.google.com/search?q=" + Uri.encode(t);
        hideKeyboard();
        web.loadUrl(u);
        leaveBar();
    }

    private static final class Uri {
        static String encode(String s) { return android.net.Uri.encode(s); }
    }

    private void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(urlBox.getWindowToken(), 0);
    }

    private void toggleFav() {
        String u = web.getUrl();
        if (u == null) return;
        if (Store.has(this, "favs", u)) {
            Store.remove(this, "favs", u);
            Toast.makeText(this, "Removed from favourites", Toast.LENGTH_SHORT).show();
        } else {
            String t = web.getTitle();
            Store.addFav(this, u, TextUtils.isEmpty(t) ? u : t, u);
            Toast.makeText(this, "Added to favourites", Toast.LENGTH_SHORT).show();
        }
        updateFav();
    }

    private void updateFav() {
        String u = web == null ? null : web.getUrl();
        favBtn.setText(u != null && Store.has(this, "favs", u) ? "★" : "☆");
        favBtn.setTextColor(u != null && Store.has(this, "favs", u) ? 0xFFFFC94D : Color.WHITE);
    }

    private void setMouse(boolean on) {
        mouse = on;
        mouseBtn.setTextColor(on ? ACCENT : Color.WHITE);
        if (on && px == 0 && py == 0) { px = web.getWidth() / 2f; py = web.getHeight() / 2f; }
        pointer.setVisibility(on && !inBar ? View.VISIBLE : View.GONE);
        pointer.invalidate();
    }

    private void enterBar() {
        inBar = true;
        pointer.setVisibility(View.GONE);
        urlBox.requestFocus();
    }

    private void leaveBar() {
        inBar = false;
        web.requestFocus();
        pointer.setVisibility(mouse ? View.VISIBLE : View.GONE);
    }

    private long downAt;

    private void tap(int action) {
        long t = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) downAt = t;
        MotionEvent e = MotionEvent.obtain(downAt, t, action, px, py, 0);
        e.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        web.dispatchTouchEvent(e);
        e.recycle();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;

        if (k == KeyEvent.KEYCODE_MENU && down) {
            if (inBar) leaveBar(); else enterBar();
            return true;
        }
        if (k == KeyEvent.KEYCODE_BACK) {
            if (!down) return true;
            if (inBar) { hideKeyboard(); leaveBar(); return true; }
            if (web.canGoBack()) { web.goBack(); return true; }
            finish();
            return true;
        }

        boolean barFocused = bar.findFocus() != null;
        if (barFocused && !inBar) inBar = true;
        if (inBar) {
            if (k == KeyEvent.KEYCODE_DPAD_DOWN && down) { hideKeyboard(); leaveBar(); return true; }
            return super.dispatchKeyEvent(e);
        }

        if (!mouse) return super.dispatchKeyEvent(e); // normal page focus navigation

        int w = web.getWidth(), h = web.getHeight();
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (e.getRepeatCount() > 0) return true;
            tap(down ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_UP);
            return true;
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (!down) { repeat = 0; return true; }
            repeat = e.getRepeatCount();
            float step = dp(Math.min(8 + repeat * 3, 40));
            int edge = dp(30);
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (py - step < edge) {
                        if (web.canScrollVertically(-1)) web.scrollBy(0, -(int) (step * 2));
                        else if (py <= edge) { enterBar(); return true; }
                        py = Math.max(edge / 2f, py - step);
                    } else py -= step;
                    break;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (py + step > h - edge) {
                        if (web.canScrollVertically(1)) web.scrollBy(0, (int) (step * 2));
                        py = Math.min(h - edge / 2f, py + step);
                    } else py += step;
                    break;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (px - step < edge && web.canScrollHorizontally(-1)) web.scrollBy(-(int) (step * 2), 0);
                    px = Math.max(0, px - step);
                    break;
                default:
                    if (px + step > w - edge && web.canScrollHorizontally(1)) web.scrollBy((int) (step * 2), 0);
                    px = Math.min(w - 1, px + step);
                    break;
            }
            pointer.invalidate();
            return true;
        }
        // Page up/down buttons and fast-forward/rewind scroll the page.
        if (down && (k == KeyEvent.KEYCODE_PAGE_DOWN || k == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)) { web.pageDown(false); return true; }
        if (down && (k == KeyEvent.KEYCODE_PAGE_UP || k == KeyEvent.KEYCODE_MEDIA_REWIND)) { web.pageUp(false); return true; }
        return super.dispatchKeyEvent(e);
    }

    @Override protected void onDestroy() {
        if (web != null) { web.stopLoading(); web.destroy(); }
        super.onDestroy();
    }

    /** The on-screen mouse pointer. */
    private final class Pointer extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();

        Pointer(Context c) {
            super(c);
            setWillNotDraw(false);
            setClickable(false);
            setFocusable(false);
            fill.setColor(Color.WHITE);
            line.setColor(0xFF0B0F17);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(dp(1.5f));
            line.setStrokeJoin(Paint.Join.ROUND);
            float u = dp(1);
            arrow.moveTo(0, 0);
            arrow.lineTo(0, 20 * u);
            arrow.lineTo(5 * u, 15.5f * u);
            arrow.lineTo(8.5f * u, 23 * u);
            arrow.lineTo(11.5f * u, 21.5f * u);
            arrow.lineTo(8 * u, 14.5f * u);
            arrow.lineTo(14 * u, 14.5f * u);
            arrow.close();
        }

        @Override public boolean onTouchEvent(MotionEvent e) { return false; }

        @Override protected void onDraw(Canvas c) {
            if (px == 0 && py == 0 && getWidth() > 0) { px = getWidth() / 2f; py = getHeight() / 2f; }
            c.save();
            c.translate(px, py);
            c.drawPath(arrow, fill);
            c.drawPath(arrow, line);
            c.restore();
        }
    }
}
