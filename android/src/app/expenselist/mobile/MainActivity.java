package app.expenselist.mobile;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.accounts.AccountManagerCallback;
import android.accounts.AccountManagerFuture;
import android.accounts.AuthenticatorException;
import android.accounts.OperationCanceledException;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.AtomicFile;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Hosts the app screen and does the three things a web page cannot: storage, Google sign-in, Drive calls. */
public class MainActivity extends Activity {
    private static final String PAGE = "file:///android_asset/index.html";
    private static final String GOOGLE = "com.google";
    /** drive.file: the app can only see files and folders it created itself. */
    private static final String SCOPE = "oauth2:https://www.googleapis.com/auth/drive.file";
    private static final String API = "https://www.googleapis.com/";
    private static final int PICK = 1, CONSENT = 2;

    private WebView web;
    private AccountManager accounts;
    private SharedPreferences prefs;
    private String pending;
    private final ExecutorService net = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        accounts = AccountManager.get(this);
        prefs = getSharedPreferences("drive", MODE_PRIVATE);
        if (state != null) pending = state.getString("pending");
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setTextZoom(Math.min(web.getSettings().getTextZoom(), 120)); // follow the phone's text size
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new Bridge(), "Native");
        web.setWebViewClient(new WebViewClient() {
            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return external(Uri.parse(url));
            }
        });
        setContentView(web);
        web.loadUrl(PAGE);
    }

    private boolean external(Uri u) {
        if ("https".equals(u.getScheme())) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
        }
        return true; // nothing but the bundled page ever loads in this view
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putString("pending", pending); }
    @Override protected void onPause() { super.onPause(); web.onPause(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); }
    @Override protected void onDestroy() { net.shutdown(); web.destroy(); web = null; super.onDestroy(); }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("AppBridge.back()", new ValueCallback<String>() {
            @Override public void onReceiveValue(String v) { if (!"true".equals(v)) finish(); }
        });
    }

    private void js(final String code) {
        runOnUiThread(new Runnable() {
            @Override public void run() { if (web != null) web.evaluateJavascript(code, null); }
        });
    }

    private void connected(boolean ok, String value) {
        if (ok) prefs.edit().putString("account", value).apply();
        pending = null;
        js("AppBridge.connected(" + ok + "," + JSONObject.quote(value) + ")");
    }

    /* ---------- connecting: choose account, then ask for consent if Google wants it ---------- */

    @SuppressWarnings("deprecation")
    private void pick() {
        try {
            startActivityForResult(AccountManager.newChooseAccountIntent(null, null, new String[]{GOOGLE}, true, null, null, null, null), PICK);
        } catch (Exception e) { connected(false, "noaccount"); }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        String name = code == PICK && data != null ? data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME) : null;
        if (code == PICK && result == RESULT_OK && name != null) { pending = name; authorize(true); }
        else if (code == CONSENT && result == RESULT_OK && pending != null) authorize(false);
        else if (code == PICK || code == CONSENT) connected(false, code == PICK ? "noaccount" : "consent");
    }

    private void authorize(final boolean mayAsk) {
        final String name = pending;
        accounts.getAuthToken(new Account(name, GOOGLE), SCOPE, null, false, new AccountManagerCallback<Bundle>() {
            @Override
            @SuppressWarnings("deprecation")
            public void run(AccountManagerFuture<Bundle> f) {
                try {
                    Bundle b = f.getResult();
                    Intent ask = (Intent) b.getParcelable(AccountManager.KEY_INTENT);
                    if (b.getString(AccountManager.KEY_AUTHTOKEN) != null) connected(true, name);
                    else if (ask != null && mayAsk) {
                        ask.setFlags(ask.getFlags() & ~Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivityForResult(ask, CONSENT);
                    } else connected(false, "setup");
                } catch (OperationCanceledException e) { connected(false, "noaccount");
                } catch (IOException e) { connected(false, "offline");
                } catch (Exception e) { connected(false, "setup"); }
            }
        }, null);
    }

    /* ---------- Drive requests: the sign-in token stays here and never reaches the page ---------- */

    private String token() throws Exception {
        String name = prefs.getString("account", null);
        if (name == null) throw new SecurityException();
        Bundle b = accounts.getAuthToken(new Account(name, GOOGLE), SCOPE, null, false, null, null).getResult();
        String t = b.getString(AccountManager.KEY_AUTHTOKEN);
        if (t == null) throw new SecurityException();
        return t;
    }

    private void call(int id, String method, String url, String type, String body) {
        int status;
        String text = "";
        try {
            if (!url.startsWith(API)) throw new SecurityException();
            for (int attempt = 0; ; attempt++) {
                String token = token();
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(20000);
                c.setReadTimeout(30000);
                c.setRequestProperty("Authorization", "Bearer " + token);
                if ("PATCH".equals(method)) { c.setRequestMethod("POST"); c.setRequestProperty("X-HTTP-Method-Override", "PATCH"); }
                else c.setRequestMethod(method);
                if (body.length() > 0) {
                    byte[] out = body.getBytes("UTF-8");
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", type);
                    c.setFixedLengthStreamingMode(out.length);
                    OutputStream o = c.getOutputStream();
                    o.write(out);
                    o.close();
                }
                status = c.getResponseCode();
                InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream();
                text = in == null ? "" : read(in);
                c.disconnect();
                if (status != 401 || attempt > 0) break;
                accounts.invalidateAuthToken(GOOGLE, token); // expired: fetch a new one and try once more
            }
        } catch (SecurityException e) { status = -2;
        } catch (OperationCanceledException e) { status = -2;
        } catch (AuthenticatorException e) { status = -3;
        } catch (IOException e) { status = -1;
        } catch (Exception e) { status = -3; }
        js("AppBridge.response(" + id + "," + status + "," + JSONObject.quote(text) + ")");
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
        in.close();
        return o.toString("UTF-8");
    }

    /** What the page can call as window.Native. */
    private class Bridge {
        private final AtomicFile file = new AtomicFile(new File(getFilesDir(), "expenses.json"));

        @JavascriptInterface
        public synchronized String load() {
            try { return read(file.openRead()); } catch (IOException e) { return ""; }
        }

        @JavascriptInterface
        public synchronized void save(String s) {
            FileOutputStream o = null;
            try { o = file.startWrite(); o.write(s.getBytes("UTF-8")); file.finishWrite(o); }
            catch (IOException e) { if (o != null) file.failWrite(o); }
        }

        @JavascriptInterface
        public void connect() { runOnUiThread(new Runnable() { @Override public void run() { pick(); } }); }

        @JavascriptInterface
        public void disconnect() { prefs.edit().remove("account").apply(); }

        @JavascriptInterface
        public void request(final int id, final String method, final String url, final String type, final String body) {
            net.execute(new Runnable() { @Override public void run() { call(id, method, url, type, body); } });
        }

        @JavascriptInterface
        public void copy(final String s) {
            runOnUiThread(new Runnable() { @Override public void run() {
                ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Expense List", s));
            } });
        }

        @JavascriptInterface
        @SuppressWarnings("deprecation")
        public String info() {
            StringBuilder hex = new StringBuilder();
            try {
                Signature s = getPackageManager().getPackageInfo(getPackageName(), PackageManager.GET_SIGNATURES).signatures[0];
                for (byte b : MessageDigest.getInstance("SHA-1").digest(s.toByteArray()))
                    hex.append(hex.length() > 0 ? ":" : "").append(String.format("%02X", b));
            } catch (Exception ignored) { }
            return "{\"pkg\":" + JSONObject.quote(getPackageName()) + ",\"sha1\":" + JSONObject.quote(hex.toString()) + "}";
        }

        @JavascriptInterface
        @SuppressWarnings("deprecation")
        public void bars(final String top, final String bottom) {
            runOnUiThread(new Runnable() { @Override public void run() {
                int t = Color.parseColor(top), b = Color.parseColor(bottom), f = 0;
                if (light(t)) f |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (light(b)) f |= 0x10; // SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR, Android 8+
                getWindow().setStatusBarColor(t);
                if (android.os.Build.VERSION.SDK_INT >= 26) getWindow().setNavigationBarColor(b);
                getWindow().getDecorView().setSystemUiVisibility(f);
            } });
        }

        private boolean light(int c) { return Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114 > 128000; }
    }
}
