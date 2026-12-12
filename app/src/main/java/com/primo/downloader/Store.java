package com.primo.downloader;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/** Favourites, history and settings, kept on the device. */
final class Store {
    private static final int MAX_HISTORY = 150;
    private Store() {}

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences("primo", Context.MODE_PRIVATE);
    }

    static JSONArray list(Context c, String key) {
        try { return new JSONArray(p(c).getString(key, "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private static void save(Context c, String key, JSONArray a) {
        p(c).edit().putString(key, a.toString()).apply();
    }

    /** Adds to the front; removes any older entry with the same value. */
    static synchronized void addTo(Context c, String key, String value, String title, String url, int max) {
        JSONArray old = list(c, key);
        JSONArray out = new JSONArray();
        try {
            JSONObject o = new JSONObject();
            o.put("value", value);
            o.put("title", title == null ? "" : title);
            o.put("url", url == null ? "" : url);
            o.put("time", System.currentTimeMillis());
            out.put(o);
            for (int i = 0; i < old.length() && out.length() < max; i++) {
                JSONObject e = old.optJSONObject(i);
                if (e != null && !value.equals(e.optString("value"))) out.put(e);
            }
        } catch (Exception ignored) { }
        save(c, key, out);
    }

    static synchronized void remove(Context c, String key, String value) {
        JSONArray old = list(c, key);
        JSONArray out = new JSONArray();
        for (int i = 0; i < old.length(); i++) {
            JSONObject e = old.optJSONObject(i);
            if (e != null && !value.equals(e.optString("value"))) out.put(e);
        }
        save(c, key, out);
    }

    static boolean has(Context c, String key, String value) {
        JSONArray a = list(c, key);
        for (int i = 0; i < a.length(); i++) {
            JSONObject e = a.optJSONObject(i);
            if (e != null && value.equals(e.optString("value"))) return true;
        }
        return false;
    }

    static void clear(Context c, String key) { save(c, key, new JSONArray()); }

    static void addHistory(Context c, String value, String title, String url) {
        addTo(c, "history", value, title, url, MAX_HISTORY);
    }

    static void addFav(Context c, String value, String title, String url) {
        addTo(c, "favs", value, title, url, 500);
    }

    // Settings
    static boolean autoInstall(Context c) { return p(c).getBoolean("autoInstall", true); }
    static boolean deleteAfter(Context c) { return p(c).getBoolean("deleteAfter", true); }
    static String homePage(Context c) { return p(c).getString("homePage", "https://www.google.com"); }

    static JSONObject settings(Context c) {
        JSONObject o = new JSONObject();
        try {
            o.put("autoInstall", autoInstall(c));
            o.put("deleteAfter", deleteAfter(c));
            o.put("homePage", homePage(c));
        } catch (Exception ignored) { }
        return o;
    }

    static void set(Context c, String key, String value) {
        SharedPreferences.Editor e = p(c).edit();
        if ("autoInstall".equals(key) || "deleteAfter".equals(key)) e.putBoolean(key, "true".equals(value));
        else if ("homePage".equals(key)) e.putString(key, Net.fixUrl(value) == null ? "https://www.google.com" : Net.fixUrl(value));
        e.apply();
    }
}
