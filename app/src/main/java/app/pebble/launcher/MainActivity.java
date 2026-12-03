package app.pebble.launcher;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.ChangedPackages;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pebble OS as the home screen.
 *
 * The whole interface is the real Pebble OS web page (assets/index.html) shown full screen in a
 * WebView, so it looks exactly like the preview. This class only does what a web page cannot:
 * it is the Android HOME app, lists and launches the installed apps, paints the system bars to
 * match the skin, and handles Back, Home and the photo picker.
 *
 * No libraries, no services, no background work. The page is served from a private fake address
 * (https://pebble.local/) straight out of the APK, so its storage persists and nothing is fetched
 * except the web fonts.
 */
public class MainActivity extends Activity {
    private static final String HOST = "pebble.local";
    private static final String START = "https://" + HOST + "/index.html";
    private static final int REQ_FILE = 71;
    private static final int NIGHT = 0xFF0A161C;

    private WebView web;
    private PackageManager pm;
    private SharedPreferences prefs;
    private ValueCallback<Uri[]> chooser;
    private int lastSeq = 0;

    // Installed-app cache, shared with the JavaScript bridge thread.
    private final Object lock = new Object();
    private String appsJson = null;
    private final Map<String, ResolveInfo> byKey = new HashMap<>();

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pm = getPackageManager();
        prefs = getSharedPreferences("pebble", MODE_PRIVATE);

        web = new WebView(this);
        setContentView(web, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        applyBars(prefs.getInt("bg", NIGHT), prefs.getBoolean("light", false));

        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true);
        }
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setTextZoom(100);
        s.setSupportMultipleWindows(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);

        web.addJavascriptInterface(new Bridge(), "PebbleAndroid");
        web.setWebViewClient(new PageClient());
        web.setWebChromeClient(new ChromeClient());

        try {
            ChangedPackages cp = pm.getChangedPackages(0);
            if (cp != null) lastSeq = cp.getSequenceNumber();
        } catch (RuntimeException ignored) {
        }
        // Read the app list in the background so All apps opens instantly.
        new Thread(new Runnable() {
            @Override
            public void run() {
                appsJson();
            }
        }).start();

        warnIfWebViewIsOld();
        web.loadUrl(START);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        web.resumeTimers();
        // Cheap check: only re-read the app list when Android says packages changed.
        try {
            ChangedPackages cp = pm.getChangedPackages(lastSeq);
            if (cp != null) {
                lastSeq = cp.getSequenceNumber();
                packagesChanged();
            }
        } catch (RuntimeException e) {
            packagesChanged();
        }
    }

    @Override
    protected void onPause() {
        // Nothing runs in the page while another app is in front: no timers, no drawing.
        web.onPause();
        web.pauseTimers();
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // The Home button was pressed: tidy the desktop.
        js("window.pebbleHome&&window.pebbleHome()");
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // A launcher never exits. The page closes menus, search or the front window.
        js("window.pebbleBack&&window.pebbleBack()");
    }

    @Override
    protected void onDestroy() {
        if (chooser != null) {
            chooser.onReceiveValue(null);
            chooser = null;
        }
        if (web != null) {
            ViewGroup parent = (ViewGroup) web.getParent();
            if (parent != null) parent.removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_FILE) {
            if (chooser != null) {
                chooser.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
                chooser = null;
            }
            return;
        }
        super.onActivityResult(req, res, data);
    }

    // ---------------------------------------------------------------- helpers

    private void js(final String code) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (web != null) web.evaluateJavascript(code, null);
            }
        });
    }

    private void toast(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
            }
        });
    }

    @SuppressWarnings("deprecation")
    private void applyBars(int color, boolean light) {
        int solid = 0xFF000000 | color;
        getWindow().setStatusBarColor(solid);
        getWindow().setNavigationBarColor(solid);
        if (web != null) web.setBackgroundColor(solid);
        View d = getWindow().getDecorView();
        int f = d.getSystemUiVisibility();
        int m = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        d.setSystemUiVisibility(light ? (f | m) : (f & ~m));
    }

    /** Pebble OS uses modern CSS. Say so if the phone's web engine is too old to draw it. */
    private void warnIfWebViewIsOld() {
        try {
            PackageInfo pi = WebView.getCurrentWebViewPackage();
            if (pi == null || pi.versionName == null) return;
            int major = Integer.parseInt(pi.versionName.split("\\.")[0]);
            if (major < 111) {
                toast("Android System WebView is old (version " + major
                        + "). Update it from your app store so Pebble looks right.");
            }
        } catch (RuntimeException ignored) {
        }
    }

    private void packagesChanged() {
        synchronized (lock) {
            appsJson = null;
            byKey.clear();
        }
        js("window.pebbleApps&&window.pebbleApps()");
    }

    // ---------------------------------------------------------------- installed apps

    private String appsJson() {
        synchronized (lock) {
            if (appsJson == null) loadApps();
            return appsJson;
        }
    }

    private ResolveInfo lookup(String key) {
        synchronized (lock) {
            if (appsJson == null) loadApps();
            return byKey.get(key);
        }
    }

    /** Caller holds the lock. */
    private void loadApps() {
        Intent q = new Intent(Intent.ACTION_MAIN, null);
        q.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(q, 0);
        final Map<ResolveInfo, String> names = new HashMap<>();
        List<ResolveInfo> keep = new ArrayList<>();
        byKey.clear();
        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null || getPackageName().equals(ri.activityInfo.packageName)) continue;
            CharSequence l = ri.loadLabel(pm);
            names.put(ri, l == null ? ri.activityInfo.packageName : l.toString());
            keep.add(ri);
        }
        Collections.sort(keep, new Comparator<ResolveInfo>() {
            @Override
            public int compare(ResolveInfo x, ResolveInfo y) {
                return names.get(x).toLowerCase(Locale.ROOT).compareTo(names.get(y).toLowerCase(Locale.ROOT));
            }
        });
        JSONArray arr = new JSONArray();
        for (ResolveInfo ri : keep) {
            String key = new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name).flattenToString();
            byKey.put(key, ri);
            try {
                arr.put(new JSONObject()
                        .put("k", key)
                        .put("p", ri.activityInfo.packageName)
                        .put("l", names.get(ri)));
            } catch (JSONException ignored) {
            }
        }
        appsJson = arr.toString();
    }

    // ---------------------------------------------------------------- the bridge the page calls

    public final class Bridge {
        /** JSON list: [{k: component, p: package, l: label}], sorted by label. */
        @JavascriptInterface
        public String apps() {
            return appsJson();
        }

        /** The app's icon as a base64 PNG (96 px), or an empty string. */
        @JavascriptInterface
        public String icon(String key) {
            ResolveInfo ri = lookup(key);
            if (ri == null) return "";
            try {
                Drawable d = ri.loadIcon(pm);
                int px = 96;
                Bitmap bm = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
                d.setBounds(0, 0, px, px);
                d.draw(new Canvas(bm));
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                bm.compress(Bitmap.CompressFormat.PNG, 100, out);
                bm.recycle();
                return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
            } catch (RuntimeException e) {
                return "";
            } catch (OutOfMemoryError e) {
                return "";
            }
        }

        /** Open an app by its component name. Returns false if it can't be opened. */
        @JavascriptInterface
        public boolean launch(String key) {
            ComponentName cn = ComponentName.unflattenFromString(key);
            if (cn == null) return false;
            final Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setComponent(cn);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            if (pm.resolveActivity(i, 0) == null) return false;
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    startSafe(i);
                }
            });
            return true;
        }

        @JavascriptInterface
        public void info(String pkg) {
            final Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    startSafe(i);
                }
            });
        }

        @JavascriptInterface
        public void uninstall(String pkg) {
            final Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg));
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    startSafe(i);
                }
            });
        }

        /** Colour the status and navigation bars like the current skin. color is "#rrggbb". */
        @JavascriptInterface
        public void bars(String color, final boolean light) {
            final int c;
            try {
                c = Color.parseColor(color);
            } catch (RuntimeException e) {
                return;
            }
            prefs.edit().putInt("bg", c).putBoolean("light", light).apply();
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    applyBars(c, light);
                }
            });
        }
    }

    private void startSafe(Intent i) {
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            Toast.makeText(this, "That isn't available for this app.", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- the page

    private final class PageClient extends WebViewClient {
        /** Serve the bundled page from the fake address. Everything else (fonts) goes to the network. */
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (!HOST.equals(u.getHost())) return null;
            String path = u.getPath();
            if (path == null || path.isEmpty() || "/".equals(path)) path = "/index.html";
            String name = path.substring(1);
            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "no-cache");
            if (name.contains("..")) return missing(headers);
            try {
                InputStream in = getAssets().open(name);
                return new WebResourceResponse(mime(name), "utf-8", 200, "OK", headers, in);
            } catch (IOException e) {
                return missing(headers);
            }
        }

        private WebResourceResponse missing(Map<String, String> headers) {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", headers,
                    new ByteArrayInputStream(new byte[0]));
        }

        private String mime(String name) {
            String n = name.toLowerCase(Locale.ROOT);
            if (n.endsWith(".html")) return "text/html";
            if (n.endsWith(".js")) return "application/javascript";
            if (n.endsWith(".css")) return "text/css";
            if (n.endsWith(".json")) return "application/json";
            if (n.endsWith(".png")) return "image/png";
            if (n.endsWith(".svg")) return "image/svg+xml";
            if (n.endsWith(".woff2")) return "font/woff2";
            return "application/octet-stream";
        }

        /** Links to other sites (Spotify, YouTube, forecast) open in the proper app or browser. */
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (HOST.equals(u.getHost())) return false;
            String sc = u.getScheme();
            if ("http".equals(sc) || "https".equals(sc) || "mailto".equals(sc) || "tel".equals(sc)) {
                Intent i = new Intent(Intent.ACTION_VIEW, u);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startSafe(i);
            }
            return true;
        }

        /** Android can kill the page's process when memory is short. Rebuild instead of crashing. */
        @Override
        public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    recreate();
                }
            });
            return true;
        }
    }

    private final class ChromeClient extends WebChromeClient {
        /** Needed for "Use your own photo" as wallpaper. */
        @Override
        public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
            if (chooser != null) chooser.onReceiveValue(null);
            chooser = cb;
            try {
                startActivityForResult(p.createIntent(), REQ_FILE);
            } catch (RuntimeException e) {
                chooser = null;
                cb.onReceiveValue(null);
            }
            return true;
        }
    }
}
