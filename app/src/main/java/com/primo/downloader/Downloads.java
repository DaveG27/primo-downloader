package com.primo.downloader;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.webkit.URLUtil;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/** Downloads files into the app's own folder and installs APKs. */
final class Downloads {
    interface Listener { void onChanged(); }

    static final class Job {
        int id;
        String url, name, title = "";
        long done, total = -1;
        String state = "downloading"; // downloading | done | failed | cancelled
        String error = "";
        File file;
        volatile boolean cancel;
    }

    private static final String INSTALL_ACTION = "com.primo.downloader.INSTALL_RESULT";
    static final List<Job> jobs = new CopyOnWriteArrayList<>();
    static Listener listener;
    static WeakReference<Activity> front = new WeakReference<>(null);
    private static int nextId = 1;
    private static BroadcastReceiver receiver;
    private static final Handler main = new Handler(Looper.getMainLooper());

    private Downloads() {}

    static File dir(Context c) {
        File d = c.getExternalFilesDir("Downloads");
        if (d == null) d = new File(c.getFilesDir(), "Downloads");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static void changed() {
        main.post(() -> { if (listener != null) listener.onChanged(); });
    }

    static JSONArray jobsJson() {
        JSONArray a = new JSONArray();
        for (Job j : jobs) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", j.id); o.put("name", j.name); o.put("title", j.title);
                o.put("done", j.done); o.put("total", j.total);
                o.put("state", j.state); o.put("error", j.error);
                o.put("apk", isApk(j.name));
                a.put(o);
            } catch (Exception ignored) { }
        }
        return a;
    }

    static boolean isApk(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).endsWith(".apk");
    }

    private static String safeName(String n) {
        n = n == null ? "" : n.replaceAll("[\\\\/:*?\"<>|\\u0000-\\u001f]", "_").trim();
        if (n.isEmpty() || n.equals(".") || n.equals("..")) n = "download";
        if (n.length() > 120) n = n.substring(n.length() - 120);
        return n;
    }

    private static File unique(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String base = name, ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) { base = name.substring(0, dot); ext = name.substring(dot); }
        for (int i = 1; i < 1000; i++) {
            f = new File(dir, base + " (" + i + ")" + ext);
            if (!f.exists()) return f;
        }
        return new File(dir, System.currentTimeMillis() + ext);
    }

    static Job start(Context ctx, String url, String title, String disposition, String mime, String cookie) {
        Context c = ctx.getApplicationContext();
        Job j = new Job();
        synchronized (Downloads.class) { j.id = nextId++; }
        j.url = url;
        j.title = title == null ? "" : title;
        j.name = safeName(URLUtil.guessFileName(url, disposition, mime));
        jobs.add(0, j);
        changed();
        new Thread(() -> run(c, j, cookie)).start();
        return j;
    }

    private static void run(Context c, Job j, String cookie) {
        HttpURLConnection d = null;
        File part = null;
        try {
            String cur = j.url;
            for (int i = 0; ; i++) {
                d = (HttpURLConnection) new URL(cur).openConnection();
                d.setInstanceFollowRedirects(true);
                d.setConnectTimeout(20000); d.setReadTimeout(60000);
                d.setRequestProperty("User-Agent", Net.UA);
                if (cookie != null && !cookie.isEmpty()) d.setRequestProperty("Cookie", cookie);
                int code = d.getResponseCode();
                String loc = d.getHeaderField("Location");
                if (code >= 300 && code < 400 && loc != null && i < 8) {
                    cur = new URL(new URL(cur), loc).toString();
                    d.disconnect();
                    continue;
                }
                if (code >= 400) throw new Exception("Server said " + code);
                break;
            }
            // Better file name from the final response, if the link didn't have one.
            String cd = d.getHeaderField("Content-Disposition");
            String type = d.getContentType();
            String better = safeName(URLUtil.guessFileName(cur, cd, type == null ? null : type.split(";")[0]));
            if ((cd != null && !cd.isEmpty()) || j.name.endsWith(".bin") || !j.name.contains(".")) j.name = better;
            if (type != null && type.contains("android.package-archive") && !isApk(j.name)) {
                j.name = j.name.replaceAll("\\.bin$", "") + ".apk";
            }
            File target = unique(dir(c), j.name);
            j.name = target.getName();
            j.total = d.getContentLength();
            part = new File(target.getPath() + ".part");
            InputStream in = d.getInputStream();
            OutputStream out = new FileOutputStream(part);
            byte[] buf = new byte[65536]; int n;
            long last = 0;
            while ((n = in.read(buf)) > 0) {
                if (j.cancel) break;
                out.write(buf, 0, n);
                j.done += n;
                long now = System.currentTimeMillis();
                if (now - last > 250) { last = now; changed(); }
            }
            out.close(); in.close();
            if (j.cancel) {
                part.delete();
                j.state = "cancelled";
                jobs.remove(j);
                changed();
                return;
            }
            if (!part.renameTo(target)) throw new Exception("Couldn't save the file");
            j.file = target;
            j.total = j.done;
            j.state = "done";
            changed();
            if (isApk(j.name) && Store.autoInstall(c)) {
                main.post(() -> {
                    Activity a = front.get();
                    if (a != null && !a.isFinishing()) install(a, target);
                });
            }
        } catch (Exception e) {
            if (part != null) part.delete();
            j.state = "failed";
            j.error = e.getMessage() == null ? "Download failed" : e.getMessage();
            changed();
        } finally {
            if (d != null) d.disconnect();
        }
    }

    static void cancel(int id) {
        for (Job j : jobs) if (j.id == id) j.cancel = true;
    }

    static void dismiss(int id) {
        for (Job j : jobs) if (j.id == id && !"downloading".equals(j.state)) jobs.remove(j);
        changed();
    }

    static JSONArray files(Context c) {
        File[] fs = dir(c).listFiles();
        JSONArray a = new JSONArray();
        if (fs == null) return a;
        Arrays.sort(fs, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
        for (File f : fs) {
            if (!f.isFile() || f.getName().endsWith(".part")) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("name", f.getName());
                o.put("size", f.length());
                o.put("time", f.lastModified());
                o.put("apk", isApk(f.getName()));
                a.put(o);
            } catch (Exception ignored) { }
        }
        return a;
    }

    static File file(Context c, String name) {
        File f = new File(dir(c), safeName(name));
        return f.exists() ? f : null;
    }

    static boolean delete(Context c, String name) {
        File f = file(c, name);
        boolean ok = f != null && f.delete();
        for (Job j : jobs) if (j.file != null && j.file.getName().equals(name)) jobs.remove(j);
        changed();
        return ok;
    }

    static long freeSpace(Context c) { return dir(c).getUsableSpace(); }

    // ---------- Installing ----------

    static void install(Activity a, File f) {
        if (f == null || !f.exists()) { toast(a, "File not found"); return; }
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            toast(a, "Turn on \"Allow from this source\" for PRIMO Downloader, then press Back and choose Install again");
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
            } catch (Exception e) {
                try { a.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS)); } catch (Exception ignored) { }
            }
            return;
        }
        register(a);
        toast(a, "Installing " + f.getName() + "…");
        new Thread(() -> {
            try {
                PackageInstaller pi = a.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                sp.setSize(f.length());
                int sid = pi.createSession(sp);
                PackageInstaller.Session ses = pi.openSession(sid);
                OutputStream so = ses.openWrite("base.apk", 0, f.length());
                InputStream fi = new FileInputStream(f);
                byte[] buf = new byte[65536]; int n;
                while ((n = fi.read(buf)) > 0) so.write(buf, 0, n);
                fi.close(); ses.fsync(so); so.close();
                int fl = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 31) fl |= PendingIntent.FLAG_MUTABLE;
                Intent done = new Intent(INSTALL_ACTION).setPackage(a.getPackageName()).putExtra("path", f.getAbsolutePath());
                PendingIntent pend = PendingIntent.getBroadcast(a, sid, done, fl);
                ses.commit(pend.getIntentSender());
                ses.close();
            } catch (Exception e) {
                main.post(() -> toast(a, "Install failed: " + e.getMessage()));
            }
        }).start();
    }

    private static void register(Activity a) {
        if (receiver != null) return;
        Context app = a.getApplicationContext();
        receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent it) {
                int st = it.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
                String path = it.getStringExtra("path");
                if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent confirm = it.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirm != null) {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        try { ctx.startActivity(confirm); } catch (Exception ignored) { }
                    }
                } else if (st == PackageInstaller.STATUS_SUCCESS) {
                    String name = path == null ? "App" : new File(path).getName();
                    Toast.makeText(ctx, name + " installed", Toast.LENGTH_LONG).show();
                    if (path != null && Store.deleteAfter(ctx)) {
                        new File(path).delete();
                        for (Job j : jobs) if (j.file != null && j.file.getAbsolutePath().equals(path)) jobs.remove(j);
                        changed();
                    }
                } else if (st != PackageInstaller.STATUS_FAILURE_ABORTED) {
                    String m = it.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                    Toast.makeText(ctx, "App not installed" + (m == null ? "" : ": " + m), Toast.LENGTH_LONG).show();
                }
            }
        };
        IntentFilter flt = new IntentFilter(INSTALL_ACTION);
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, flt, Context.RECEIVER_NOT_EXPORTED);
        else app.registerReceiver(receiver, flt);
    }

    static void toast(Context c, String m) {
        main.post(() -> Toast.makeText(c.getApplicationContext(), m, Toast.LENGTH_LONG).show());
    }
}
