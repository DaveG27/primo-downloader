package com.primo.downloader;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

final class Net {
    static final String UA = "Mozilla/5.0 (Linux; Android 11) PRIMO Downloader";
    private Net() {}

    static boolean isCode(String s) { return s != null && s.trim().matches("\\d{4,8}"); }

    /** Adds https:// when missing; null if it can't be a web link. */
    static String fixUrl(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty() || s.contains(" ")) return null;
        if (!s.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) s = "https://" + s;
        String low = s.toLowerCase(Locale.ROOT);
        if (!low.startsWith("http://") && !low.startsWith("https://")) return null;
        try {
            URL u = new URL(s);
            if (!okHost(u.getHost())) return null;
        } catch (Exception e) { return null; }
        return s;
    }

    // File types people type by mistake instead of a full link (e.g. "app-latest.apk").
    private static final String FILE_EXT = "(?i)(apk|apks|xapk|obb|zip|rar|7z|exe|msi|bin|img|iso|mp4|mkv|avi|mov|mp3|m3u|m3u8|jpg|jpeg|png|gif|webp|pdf|txt|json|xml|html?)";

    static boolean okHost(String h) {
        if (h == null) return false;
        if (h.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return true;
        String[] parts = h.split("\\.", -1);
        if (parts.length < 2) return false;
        for (String p : parts) if (p.isEmpty()) return false;
        String tld = parts[parts.length - 1];
        if (!tld.matches("(?i)([a-z]{2,24}|xn--[a-z0-9-]+)")) return false;
        return !tld.matches(FILE_EXT);
    }

    static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000); c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", UA);
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) throw new IOException("HTTP " + code);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[16384]; int k;
            while ((k = in.read(b)) > 0) bo.write(b, 0, k);
            in.close();
            String body = new String(bo.toByteArray(), "UTF-8");
            if (code == 404) throw new IOException("404");
            if (code >= 400) throw new IOException("HTTP " + code);
            return body;
        } finally { c.disconnect(); }
    }

    /** Looks up a short code. Returns {code,url,name}. */
    static JSONObject resolve(String code) throws IOException {
        try {
            return new JSONObject(get(BuildConfig.API + "/api/code?code=" + code.trim()));
        } catch (IOException e) {
            if ("404".equals(e.getMessage())) throw new IOException("No link found for code " + code.trim());
            throw new IOException("Couldn't reach PRIMO Downloader — check the internet");
        } catch (Exception e) {
            throw new IOException("Couldn't read the code");
        }
    }

    static final class Probe {
        String finalUrl, type = "", disposition = "";
    }

    /** Finds out if a link is a file to download or a web page to show. */
    static Probe probe(String url) {
        Probe p = new Probe();
        p.finalUrl = url;
        for (String method : new String[]{"HEAD", "GET"}) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setRequestMethod(method);
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(10000); c.setReadTimeout(10000);
                c.setRequestProperty("User-Agent", UA);
                // Follow redirects across http/https by hand.
                String cur = url;
                for (int i = 0; i < 8; i++) {
                    int code = c.getResponseCode();
                    if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                        cur = new URL(new URL(cur), c.getHeaderField("Location")).toString();
                        c.disconnect();
                        c = (HttpURLConnection) new URL(cur).openConnection();
                        c.setRequestMethod(method);
                        c.setConnectTimeout(10000); c.setReadTimeout(10000);
                        c.setRequestProperty("User-Agent", UA);
                        continue;
                    }
                    if (code >= 400 && "HEAD".equals(method)) throw new IOException("no head");
                    break;
                }
                p.finalUrl = cur;
                p.type = String.valueOf(c.getContentType()).toLowerCase(Locale.ROOT);
                String d = c.getHeaderField("Content-Disposition");
                p.disposition = d == null ? "" : d;
                return p;
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.disconnect();
            }
        }
        return p;
    }

    static boolean looksLikeFile(String url, Probe p) {
        String path = url.toLowerCase(Locale.ROOT).replaceAll("[?#].*$", "");
        if (path.endsWith(".apk") || path.endsWith(".apks") || path.endsWith(".xapk")) return true;
        if (p == null) return false;
        if (p.disposition.toLowerCase(Locale.ROOT).contains("attachment")) return true;
        String t = p.type;
        if (t.isEmpty() || "null".equals(t)) return false;
        if (t.startsWith("text/") || t.contains("html") || t.contains("xml") || t.startsWith("image/")) return false;
        return true;
    }
}
