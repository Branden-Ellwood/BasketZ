package com.belcore.basketcompare;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {

    private static final String HOST = "appassets.androidplatform.net";
    private static final String START_URL = "https://" + HOST + "/assets/index.html";
    private static final int MAX_SHARED_CHARS = 200000;

    private WebView web;
    private Updater updater;
    private boolean pageReady = false;
    private String pendingShare = null;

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

        /** Version of the app and of the page it is showing. */
        @JavascriptInterface
        public String appInfo() {
            try {
                return updater.info().toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        /** Looks for a newer version. The answer arrives through window.bzUpdate. */
        @JavascriptInterface
        public void checkUpdate() {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        sendUpdate(updater.check());
                    } catch (Exception e) {
                        sendUpdateError("Could not check. Are you online?");
                    }
                }
            }).start();
        }

        /** Downloads the newest version, checks it, then applies it (page) or opens the installer (app). */
        @JavascriptInterface
        public void applyUpdate() {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Object[] r = updater.download();
                        JSONObject o = updater.info();
                        o.put("ok", true);
                        o.put("done", r[0]);
                        if ("apk".equals(r[0])) {
                            if (!installApk((File) r[1])) {
                                o.put("done", "permission");
                            }
                        }
                        sendUpdate(o);
                    } catch (Exception e) {
                        sendUpdateError(e.getMessage() == null ? "The update failed" : e.getMessage());
                    }
                }
            }).start();
        }

        /** Goes back to the page that came inside the installed app. */
        @JavascriptInterface
        public void useBundled() {
            updater.useBundled();
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    web.loadUrl(START_URL);
                }
            });
        }

        /** Reloads the page, used after a page update was applied. */
        @JavascriptInterface
        public void reloadPage() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    web.loadUrl(START_URL);
                }
            });
        }
    }

    private void sendUpdate(JSONObject o) {
        final String js = "window.bzUpdate && window.bzUpdate(" + JSONObject.quote(o.toString()) + ");";
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (web != null) {
                    web.evaluateJavascript(js, null);
                }
            }
        });
    }

    private void sendUpdateError(String msg) {
        try {
            sendUpdate(new JSONObject().put("ok", false).put("error", msg));
        } catch (Exception e) {
            // nothing more to do
        }
    }

    /** Opens Android's installer. Android asks the person once to allow installs from this app. */
    private boolean installApk(File f) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            return false;
        }
        Uri u = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(u, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        return true;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        updater = new Updater(this);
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
                Uri u = request.getUrl();
                if (!HOST.equals(u.getHost())) {
                    return null; // other addresses (price sync, fonts) load as before
                }
                // A page update that was downloaded and verified replaces the bundled page.
                File served = updater.servedFile();
                if (served != null && "/assets/index.html".equals(u.getPath())) {
                    try {
                        Map<String, String> h = new HashMap<String, String>();
                        h.put("Cache-Control", "no-store");
                        return new WebResourceResponse("text/html", "UTF-8", 200, "OK", h, new FileInputStream(served));
                    } catch (Exception e) {
                        // fall back to the bundled page
                    }
                }
                return loader.shouldInterceptRequest(u);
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
        web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.destroy();
        }
        super.onDestroy();
    }
}
