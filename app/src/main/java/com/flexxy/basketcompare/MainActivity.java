package com.flexxy.basketcompare;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.File;
import java.util.Locale;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewAssetLoader;

import org.json.JSONObject;

public class MainActivity extends Activity {

    private static final String HOST = "appassets.androidplatform.net";
    private static final String START_URL = "https://" + HOST + "/assets/index.html";
    private static final int MAX_SHARED_CHARS = 200000;

    private WebView web;
    private boolean pageReady = false;
    private String pendingShare = null;

    // Self-update: only downloads from this project's GitHub releases.
    private static final String UPDATE_PREFIX = "https://github.com/branden-ellwood/basketz/releases/download/";
    private String pendingUpdateUrl = null;
    private long downloadId = -1;
    private boolean receiverRegistered = false;
    private boolean apkReady = false;
    private boolean resumed = false;
    private File updateFile = null;

    /** Functions the page can call. Only the bundled page is ever loaded, see shouldOverrideUrlLoading. */
    public class Bridge {
        @JavascriptInterface
        public void shareText(final String text) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_TEXT, text);
                    Intent chooser = Intent.createChooser(send, "Share prices");
                    chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                            new ComponentName[]{new ComponentName(MainActivity.this, MainActivity.class)});
                    startActivity(chooser);
                }
            });
        }

        @JavascriptInterface
        public void copyText(final String text) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("BasketZ prices", text));
                    }
                }
            });
        }

        @JavascriptInterface
        public String appVersion() {
            try {
                PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                long code = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                return code + "|" + pi.versionName;
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public void installUpdate(final String url) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    startUpdate(url);
                }
            });
        }

        @JavascriptInterface
        public String readClipboard() {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null
                        && cm.getPrimaryClip().getItemCount() > 0) {
                    CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(MainActivity.this);
                    return t == null ? "" : t.toString();
                }
            } catch (Exception e) {
                // fall through
            }
            return "";
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        web = new WebView(this);
        setContentView(web);

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);

        // Serves the bundled app from a secure https origin so saved prices
        // (localStorage) stay put and the clipboard works.
        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web.addJavascriptInterface(new Bridge(), "BasketBridge");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if (HOST.equals(u.getHost())) {
                    return false;
                }
                // Never navigate the app window away from the bundled page.
                String scheme = u.getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, u));
                    } catch (Exception e) {
                        // no browser available
                    }
                }
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                deliverPendingShare();
            }
        });

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
        } else {
            web.loadUrl(START_URL);
            handleIntent(getIntent());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    /** Text shared into the app (for example a friend's price message from WhatsApp) opens the import preview. */
    private void handleIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        if (Intent.ACTION_SEND.equals(intent.getAction()) && "text/plain".equals(intent.getType())) {
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (text != null && !text.isEmpty()) {
                if (text.length() > MAX_SHARED_CHARS) {
                    text = text.substring(0, MAX_SHARED_CHARS);
                }
                pendingShare = text;
                deliverPendingShare();
            }
        }
    }

    private void deliverPendingShare() {
        if (pendingShare == null || web == null || !pageReady) {
            return;
        }
        String js = "window.bcIncoming && window.bcIncoming(" + JSONObject.quote(pendingShare) + ");";
        pendingShare = null;
        web.evaluateJavascript(js, null);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        web.saveState(outState);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        web.onResume();
        // Back from the "allow installs" settings screen: carry on with the update.
        if (pendingUpdateUrl != null && canInstall()) {
            String u = pendingUpdateUrl;
            pendingUpdateUrl = null;
            startUpdate(u);
        }
        if (apkReady) {
            launchInstaller();
        }
    }

    private boolean canInstall() {
        return Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls();
    }

    private void openInBrowser(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            // no browser available
        }
    }

    /** Downloads the new APK, then opens Android's install screen. Any failure falls back to the browser. */
    private void startUpdate(String url) {
        if (url == null || !url.toLowerCase(Locale.ROOT).startsWith(UPDATE_PREFIX)) {
            return;
        }
        try {
            if (!canInstall()) {
                pendingUpdateUrl = url;
                Toast.makeText(this, "Allow BasketZ to install updates, then come back.", Toast.LENGTH_LONG).show();
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                return;
            }
            File dir = getExternalFilesDir(null);
            if (dir == null) {
                openInBrowser(url);
                return;
            }
            updateFile = new File(dir, "update.apk");
            if (updateFile.exists()) {
                updateFile.delete();
            }
            apkReady = false;
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
            req.setDestinationUri(Uri.fromFile(updateFile));
            req.setTitle("BasketZ update");
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            downloadId = dm.enqueue(req);
            registerDownloadReceiver();
            Toast.makeText(this, "Downloading the update...", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            openInBrowser(url);
        }
    }

    private void registerDownloadReceiver() {
        if (receiverRegistered) {
            return;
        }
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (id != downloadId) {
                    return;
                }
                boolean ok = false;
                try {
                    DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                    Cursor c = dm.query(new DownloadManager.Query().setFilterById(id));
                    if (c != null) {
                        if (c.moveToFirst()) {
                            ok = c.getInt(c.getColumnIndex(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL;
                        }
                        c.close();
                    }
                } catch (Exception e) {
                    ok = false;
                }
                if (!ok) {
                    Toast.makeText(MainActivity.this, "The update download failed. Try again.", Toast.LENGTH_LONG).show();
                    return;
                }
                apkReady = true;
                if (resumed) {
                    launchInstaller();
                }
            }
        };
        IntentFilter f = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(r, f, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(r, f);
        }
        receiverRegistered = true;
    }

    private void launchInstaller() {
        if (updateFile == null || !updateFile.exists()) {
            apkReady = false;
            return;
        }
        apkReady = false;
        try {
            Uri apk = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", updateFile);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(apk, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open the installer.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.destroy();
        }
        super.onDestroy();
    }
}
