package com.belcore.basketcompare;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Checks this app's GitHub Releases for a newer version.
 * Only https addresses inside this one repository are ever downloaded, and every file is checked
 * against the SHA-256 published in the release's version.json before it is used.
 */
final class Updater {
    static final String REPO = "Branden-Ellwood/BasketZ";
    static final String APK_NAME = "BasketZ.apk";
    private static final String DL_PREFIX = "https://github.com/" + REPO + "/releases/download/";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final int MAX_BYTES = 30 * 1024 * 1024;

    private final Context ctx;
    private final SharedPreferences prefs;

    Updater(Context c) {
        ctx = c.getApplicationContext();
        prefs = ctx.getSharedPreferences("updater", Context.MODE_PRIVATE);
    }

    @SuppressWarnings("deprecation")
    private PackageInfo pkg() throws Exception {
        return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
    }

    @SuppressWarnings("deprecation")
    int installedCode() {
        try {
            PackageInfo p = pkg();
            return (int) (Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode);
        } catch (Exception e) {
            return 0;
        }
    }

    String installedName() {
        try {
            return pkg().versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    File webFile() {
        return new File(new File(ctx.getFilesDir(), "web"), "index.html");
    }

    /** Version code of a downloaded page, or 0 when the bundled page is the newest. */
    private int webCode() {
        int c = prefs.getInt("webCode", 0);
        return (c > installedCode() && webFile().isFile()) ? c : 0;
    }

    /** The downloaded page to show instead of the bundled one, or null. */
    File servedFile() {
        return webCode() > 0 ? webFile() : null;
    }

    int contentCode() {
        int w = webCode();
        return w > 0 ? w : installedCode();
    }

    String contentName() {
        return webCode() > 0 ? prefs.getString("webName", "?") : installedName();
    }

    void useBundled() {
        webFile().delete();
        prefs.edit().remove("webCode").remove("webName").apply();
    }

    JSONObject info() throws Exception {
        JSONObject o = new JSONObject();
        o.put("app", installedName());
        o.put("appCode", installedCode());
        o.put("content", contentName());
        o.put("contentCode", contentCode());
        o.put("downloaded", webCode() > 0);
        return o;
    }

    private byte[] fetch(String url) throws Exception {
        if (!(url.equals(API) || url.startsWith(DL_PREFIX))) {
            throw new IOException("Blocked address");
        }
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream");
        c.setRequestProperty("User-Agent", "BelCore-updater");
        try {
            if (c.getResponseCode() != 200) {
                throw new IOException("Server answered " + c.getResponseCode());
            }
            if (!c.getURL().getProtocol().equals("https")) {
                throw new IOException("Not secure");
            }
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) {
                    throw new IOException("File too large");
                }
            }
            return out.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    private static String sha256(byte[] b) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(b);
        StringBuilder s = new StringBuilder();
        for (byte x : d) {
            s.append(String.format("%02x", x));
        }
        return s.toString();
    }

    private static String assetUrl(JSONArray assets, String name) throws Exception {
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.getJSONObject(i);
            if (name.equals(a.optString("name"))) {
                String u = a.optString("browser_download_url");
                return u.startsWith(DL_PREFIX) ? u : null;
            }
        }
        return null;
    }

    private JSONObject[] latest() throws Exception {
        JSONObject rel = new JSONObject(new String(fetch(API), "UTF-8"));
        JSONArray assets = rel.getJSONArray("assets");
        String vu = assetUrl(assets, "version.json");
        if (vu == null) {
            throw new IOException("This release has no version information");
        }
        JSONObject v = new JSONObject(new String(fetch(vu), "UTF-8"));
        JSONObject a = new JSONObject();
        a.put("index", assetUrl(assets, "index.html"));
        a.put("apk", assetUrl(assets, APK_NAME));
        return new JSONObject[]{v, a};
    }

    private String kindFor(JSONObject v) {
        if (v.optInt("code", 0) <= contentCode()) {
            return "none";
        }
        return v.optInt("minApk", 0) > installedCode() ? "apk" : "content";
    }

    JSONObject check() throws Exception {
        JSONObject v = latest()[0];
        JSONObject o = info();
        o.put("ok", true);
        o.put("kind", kindFor(v));
        o.put("latest", v.optString("name"));
        o.put("latestCode", v.optInt("code", 0));
        o.put("notes", v.optJSONArray("notes") == null ? new JSONArray() : v.optJSONArray("notes"));
        return o;
    }

    /** Downloads and verifies the newest version. A page update is applied; an app update returns its file. */
    Object[] download() throws Exception {
        JSONObject[] r = latest();
        JSONObject v = r[0];
        String kind = kindFor(v);
        if (kind.equals("none")) {
            return new Object[]{"none", null};
        }
        if (kind.equals("content")) {
            String url = r[1].optString("index", "");
            if (url.isEmpty()) {
                throw new IOException("Page file missing from release");
            }
            byte[] b = fetch(url);
            if (!sha256(b).equalsIgnoreCase(v.optString("webSha256"))) {
                throw new IOException("The download did not match its fingerprint, so it was not used");
            }
            if (b.length < 2000 || !new String(b, "UTF-8").contains("<title>")) {
                throw new IOException("The download does not look like the app");
            }
            File f = webFile();
            File dir = f.getParentFile();
            if (!dir.isDirectory() && !dir.mkdirs()) {
                throw new IOException("No room to store the update");
            }
            File tmp = new File(dir, "index.html.tmp");
            FileOutputStream o = new FileOutputStream(tmp);
            try {
                o.write(b);
            } finally {
                o.close();
            }
            if (!tmp.renameTo(f)) {
                throw new IOException("Could not save the update");
            }
            prefs.edit().putInt("webCode", v.getInt("code")).putString("webName", v.optString("name")).apply();
            return new Object[]{"content", null};
        }
        String url = r[1].optString("apk", "");
        if (url.isEmpty()) {
            throw new IOException("App file missing from release");
        }
        byte[] b = fetch(url);
        if (!sha256(b).equalsIgnoreCase(v.optString("apkSha256"))) {
            throw new IOException("The download did not match its fingerprint, so it was not used");
        }
        File dir = new File(ctx.getCacheDir(), "updates");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("No room to store the update");
        }
        File f = new File(dir, APK_NAME);
        FileOutputStream o = new FileOutputStream(f);
        try {
            o.write(b);
        } finally {
            o.close();
        }
        return new Object[]{"apk", f};
    }
}
