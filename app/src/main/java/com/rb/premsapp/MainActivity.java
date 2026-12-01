package com.rb.premsapp;

import android.app.DownloadManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.security.KeyChain;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.webkit.ClientCertRequest;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.button.MaterialButton;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final String BASE = "https://prems-dr.iemop.ph/#/";
    private static final String HOST = "prems-dr.iemop.ph";

    private enum Screen { DASH, WEB, CARDS }

    private enum Phase { CHECK, NEED_LOGIN, LOGGING_IN, WEB_LOGIN, READY }

    private interface JsCb { void on(JSONObject o); }

    private static final int GREEN = 0xFF2E7D32;
    private static final String[] STAT_NAMES = {
            "Active", "Reserved", "For Sale", "Pending", "Surrendered", "Retired", "Expired"};
    private static final int[] STAT_COLORS = {
            0xFF2E7D32, 0xFF1565C0, 0xFF00897B, 0xFFF9A825, 0xFF6A1B9A, 0xFF546E7A, 0xFFC62828};

    private final Handler h = new Handler(Looper.getMainLooper());

    private DrawerLayout drawer;
    private Toolbar toolbar;
    private WebView web;
    private ProgressBar progress;
    private SwipeRefreshLayout dashRefresh;
    private LinearLayout statsBox, retireCard, expireCard, drawerContent, cardsPanel, loginForm;
    private TextView tvUpdated, tvRetireLabel, tvRetireNum, tvExpiring;
    private TextView tvLoginError, tvChecking;
    private View loginOverlay, loginSpinner;
    private EditText inUser, inPass, cardSearch;
    private TextView cardInfo;
    private RecyclerView cardList;
    private TextView bellBadge;
    private String badgeText = "";

    private SharedPreferences prefs;
    private String premsJs = "";
    private Screen screen = Screen.DASH;
    private Phase phase = Phase.CHECK;
    private long phaseStart = System.currentTimeMillis();
    private int dashTries = 0;
    private int cardTries = 0;
    private String webTitle = "";
    private String loadError = "";
    private final CardAdapter cardAdapter = new CardAdapter();

    private ValueCallback<Uri[]> filePathCb;
    private final ActivityResultLauncher<Intent> chooser = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), res -> {
                if (filePathCb == null) return;
                Uri[] r = null;
                if (res.getData() != null) {
                    r = WebChromeClient.FileChooserParams.parseResult(res.getResultCode(), res.getData());
                }
                filePathCb.onReceiveValue(r);
                filePathCb = null;
            });

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences("prems", MODE_PRIVATE);
        premsJs = loadAsset("prems.js");

        drawer = findViewById(R.id.drawer);
        toolbar = findViewById(R.id.toolbar);
        web = findViewById(R.id.web);
        progress = findViewById(R.id.progress);
        dashRefresh = findViewById(R.id.dashRefresh);
        statsBox = findViewById(R.id.statsBox);
        retireCard = findViewById(R.id.retireCard);
        expireCard = findViewById(R.id.expireCard);
        drawerContent = findViewById(R.id.drawerContent);
        cardsPanel = findViewById(R.id.cardsPanel);
        loginForm = findViewById(R.id.loginForm);
        tvUpdated = findViewById(R.id.tvUpdated);
        tvRetireLabel = findViewById(R.id.tvRetireLabel);
        tvRetireNum = findViewById(R.id.tvRetireNum);
        tvExpiring = findViewById(R.id.tvExpiring);
        tvLoginError = findViewById(R.id.tvLoginError);
        tvChecking = findViewById(R.id.tvChecking);
        loginOverlay = findViewById(R.id.loginOverlay);
        loginSpinner = findViewById(R.id.loginSpinner);
        inUser = findViewById(R.id.inUser);
        inPass = findViewById(R.id.inPass);
        cardSearch = findViewById(R.id.cardSearch);
        cardInfo = findViewById(R.id.cardInfo);
        cardList = findViewById(R.id.cardList);

        setSupportActionBar(toolbar);
        toolbar.setNavigationIcon(tinted(R.drawable.ic_menu, Color.WHITE));
        toolbar.setNavigationOnClickListener(v -> drawer.openDrawer(Gravity.START));

        cardBg(retireCard, 0xFFFFF8E1, 0xFFFFE082);
        cardBg(expireCard, 0xFFFFEBEE, 0xFFEF9A9A);

        setupWebView();
        buildDrawer();
        setupCards();
        setupLogin();
        renderCachedDash();

        dashRefresh.setColorSchemeColors(GREEN);
        dashRefresh.setOnRefreshListener(this::refreshDash);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (drawer.isDrawerOpen(Gravity.START)) {
                    drawer.closeDrawers();
                } else if (loginOverlay.getVisibility() == View.VISIBLE) {
                    finish();
                } else if (screen == Screen.CARDS) {
                    show(Screen.WEB);
                } else if (screen == Screen.WEB && web.canGoBack()) {
                    web.goBack();
                } else if (screen == Screen.WEB) {
                    goDashboard();
                } else {
                    finish();
                }
            }
        });

        lockDrawer(true);
        phase = Phase.CHECK;
        phaseStart = System.currentTimeMillis();
        show(Screen.DASH);
        web.loadUrl(BASE);
        h.postDelayed(this::pollState, 1200);
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (web != null) web.destroy();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ helpers

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private Drawable tinted(int res, int color) {
        Drawable d = ContextCompat.getDrawable(this, res);
        if (d == null) return null;
        d = DrawableCompat.wrap(d.mutate());
        DrawableCompat.setTint(d, color);
        return d;
    }

    private void cardBg(View v, int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(14));
        g.setStroke(dp(1), stroke);
        v.setBackground(g);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private String loadAsset(String name) {
        try (InputStream in = getAssets().open(name);
             ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) > 0) bo.write(buf, 0, r);
            return bo.toString("UTF-8");
        } catch (IOException e) {
            return "";
        }
    }

    private void lockDrawer(boolean locked) {
        drawer.setDrawerLockMode(locked ? DrawerLayout.LOCK_MODE_LOCKED_CLOSED
                : DrawerLayout.LOCK_MODE_UNLOCKED);
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        View v = getCurrentFocus();
        if (imm != null && v != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    /** Runs a JS expression from prems.js and hands back the parsed JSON (or null). */
    private void js(String expr, JsCb cb) {
        String code = "(function(){try{return " + expr
                + "}catch(e){return JSON.stringify({err:String(e)})}})()";
        web.evaluateJavascript(code, raw -> {
            JSONObject o = null;
            try {
                Object v = new JSONTokener(raw == null ? "null" : raw).nextValue();
                if (v instanceof String) o = new JSONObject((String) v);
            } catch (Exception ignored) {
            }
            if (cb != null) cb.on(o);
        });
    }

    // ------------------------------------------------------------------ webview

    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setSupportZoom(false);
        s.setLoadWithOverviewMode(true);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String host = u.getHost();
                if (host != null && !host.endsWith("iemop.ph")) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, u));
                    } catch (Exception ignored) {
                    }
                    return true;
                }
                return false;
            }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap f) {
                loadError = "";
                progress.setVisibility(View.VISIBLE);
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) {
                    loadError = "Can't load PREMS (" + e.getDescription() + ").";
                }
            }

            // PREMS asks for the digital certificate installed on this phone.
            @Override
            public void onReceivedClientCertRequest(WebView v, ClientCertRequest req) {
                String saved = prefs.getString("certAlias", null);
                if (saved != null) {
                    useCert(req, saved);
                    return;
                }
                KeyChain.choosePrivateKeyAlias(MainActivity.this, alias -> {
                    if (alias == null) {
                        req.ignore();
                        return;
                    }
                    prefs.edit().putString("certAlias", alias).apply();
                    useCert(req, alias);
                }, req.getKeyTypes(), req.getPrincipals(), req.getHost(), req.getPort(), null);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                progress.setVisibility(View.GONE);
                v.evaluateJavascript(premsJs, null);
                CookieManager.getInstance().flush();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int p) {
                progress.setProgress(p);
                progress.setVisibility(p >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (filePathCb != null) filePathCb.onReceiveValue(null);
                filePathCb = cb;
                try {
                    chooser.launch(p.createIntent());
                } catch (Exception e) {
                    filePathCb = null;
                    return false;
                }
                return true;
            }
        });

        web.setDownloadListener((url, ua, cd, mime, len) -> {
            if (url.startsWith("blob:")) {
                toast("This file can only be saved from the website view.");
                return;
            }
            try {
                DownloadManager.Request rq = new DownloadManager.Request(Uri.parse(url));
                String ck = CookieManager.getInstance().getCookie(url);
                if (ck != null) rq.addRequestHeader("Cookie", ck);
                rq.addRequestHeader("User-Agent", ua);
                rq.setMimeType(mime);
                rq.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                String fn = URLUtil.guessFileName(url, cd, mime);
                rq.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fn);
                DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                dm.enqueue(rq);
                toast("Downloading " + fn);
            } catch (Exception e) {
                toast("Download failed");
            }
        });
    }

    private void useCert(final ClientCertRequest req, final String alias) {
        new Thread(() -> {
            try {
                PrivateKey key = KeyChain.getPrivateKey(this, alias);
                X509Certificate[] chain = KeyChain.getCertificateChain(this, alias);
                if (key != null && chain != null) {
                    req.proceed(key, chain);
                } else {
                    prefs.edit().remove("certAlias").apply();
                    req.ignore();
                }
            } catch (Exception e) {
                prefs.edit().remove("certAlias").apply();
                req.ignore();
            }
        }).start();
    }

    // ------------------------------------------------------------------ sign-in flow

    private void setupLogin() {
        String saved = prefs.getString("user", "");
        inUser.setText(saved);
        findViewById(R.id.btnLogin).setOnClickListener(v -> doLogin());
        findViewById(R.id.tvWebLogin).setOnClickListener(v -> useWebLogin());
    }

    private void showLoginForm(String msg) {
        phase = Phase.NEED_LOGIN;
        loginOverlay.setVisibility(View.VISIBLE);
        loginSpinner.setVisibility(View.GONE);
        tvChecking.setVisibility(View.GONE);
        loginForm.setVisibility(View.VISIBLE);
        if (msg == null || msg.isEmpty()) {
            tvLoginError.setVisibility(View.GONE);
        } else {
            tvLoginError.setText(msg);
            tvLoginError.setVisibility(View.VISIBLE);
        }
    }

    private void showChecking(String text) {
        loginOverlay.setVisibility(View.VISIBLE);
        loginSpinner.setVisibility(View.VISIBLE);
        tvChecking.setText(text);
        tvChecking.setVisibility(View.VISIBLE);
        loginForm.setVisibility(View.GONE);
    }

    private void doLogin() {
        String u = inUser.getText() == null ? "" : inUser.getText().toString().trim();
        String p = inPass.getText() == null ? "" : inPass.getText().toString();
        if (u.isEmpty() || p.isEmpty()) {
            showLoginForm("Enter your username and password.");
            return;
        }
        hideKeyboard();
        prefs.edit().putString("user", u).apply();
        showChecking("Signing in...");
        phase = Phase.LOGGING_IN;
        phaseStart = System.currentTimeMillis();
        web.evaluateJavascript(premsJs, null);
        js("__prems.login(" + JSONObject.quote(u) + "," + JSONObject.quote(p) + ")", o -> {
            if (o == null || !o.optBoolean("ok")) {
                showLoginForm(loadError.isEmpty()
                        ? "The PREMS sign-in page isn't ready. Pull the page again with Login, or use website login."
                        : loadError + " Use website login to pick your certificate.");
                web.reload();
                return;
            }
            phaseStart = System.currentTimeMillis();
            h.postDelayed(this::pollState, 1000);
        });
    }

    private void useWebLogin() {
        phase = Phase.WEB_LOGIN;
        phaseStart = System.currentTimeMillis();
        loginOverlay.setVisibility(View.GONE);
        show(Screen.WEB);
        h.postDelayed(this::pollState, 1000);
    }

    private void pollState() {
        if (phase == Phase.READY || phase == Phase.NEED_LOGIN) return;
        js("__prems.state()", o -> {
            boolean app = o != null && o.optBoolean("app");
            boolean login = o != null && o.optBoolean("login");
            String err = o == null ? "" : o.optString("err", "");
            long elapsed = System.currentTimeMillis() - phaseStart;
            if (phase == Phase.CHECK) {
                if (app) enterReady();
                else if (login || elapsed > 12000) showLoginForm(loadError.isEmpty() ? null : loadError + " Try Login, or use website login.");
            } else if (phase == Phase.LOGGING_IN) {
                if (app) {
                    enterReady();
                } else if (!err.isEmpty() && elapsed > 1500) {
                    inPass.setText("");
                    showLoginForm(err);
                } else if (elapsed > 14000) {
                    inPass.setText("");
                    showLoginForm("Sign-in did not complete. Check your username and password.");
                }
            } else if (phase == Phase.WEB_LOGIN) {
                if (app) enterReady();
            }
            if (phase == Phase.CHECK || phase == Phase.LOGGING_IN || phase == Phase.WEB_LOGIN) {
                h.postDelayed(this::pollState, 1000);
            }
        });
    }

    private void enterReady() {
        phase = Phase.READY;
        inPass.setText("");
        loginOverlay.setVisibility(View.GONE);
        lockDrawer(false);
        show(Screen.DASH);
        dashTries = 0;
        dashTick();
    }

    private void signOut() {
        drawer.closeDrawers();
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        WebStorage.getInstance().deleteAllData();
        prefs.edit().remove("dash").remove("ts").apply();
        statsBox.removeAllViews();
        renderCachedDash();
        lockDrawer(true);
        showChecking("Signing out...");
        phase = Phase.CHECK;
        phaseStart = System.currentTimeMillis();
        web.loadUrl("about:blank");
        h.postDelayed(() -> web.loadUrl(BASE), 300);
        h.postDelayed(this::pollState, 1800);
    }

    // ------------------------------------------------------------------ dashboard

    private void goDashboard() {
        show(Screen.DASH);
        refreshDash();
    }

    private void refreshDash() {
        dashRefresh.setRefreshing(true);
        web.loadUrl(BASE);
        h.postDelayed(() -> web.reload(), 250);
        dashTries = 0;
        h.postDelayed(this::dashTick, 1800);
    }

    private void dashTick() {
        js("__prems.dashboard()", o -> {
            if (o != null && o.optBoolean("found")) {
                prefs.edit().putString("dash", o.toString()).putLong("ts", System.currentTimeMillis()).apply();
                renderDash(o, System.currentTimeMillis());
                dashRefresh.setRefreshing(false);
            } else if (++dashTries < 12) {
                h.postDelayed(this::dashTick, 1200);
            } else {
                dashRefresh.setRefreshing(false);
                if (prefs.getString("dash", null) != null) toast("Couldn't refresh. Showing last saved numbers.");
            }
        });
    }

    private void renderCachedDash() {
        String s = prefs.getString("dash", null);
        if (s == null) {
            renderDash(new JSONObject(), 0);
            return;
        }
        try {
            renderDash(new JSONObject(s), prefs.getLong("ts", 0));
        } catch (Exception e) {
            renderDash(new JSONObject(), 0);
        }
    }

    private void renderDash(JSONObject d, long ts) {
        JSONObject st = d.optJSONObject("stats");
        statsBox.removeAllViews();
        LinearLayout row = null;
        for (int i = 0; i < STAT_NAMES.length; i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                statsBox.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            String v = st == null ? "--" : st.optString(STAT_NAMES[i], "--");
            row.addView(tile(STAT_NAMES[i], v, STAT_COLORS[i]));
            if (i == STAT_NAMES.length - 1 && i % 2 == 0) {
                View sp = new View(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f);
                lp.setMargins(dp(6), dp(6), dp(6), dp(6));
                row.addView(sp, lp);
            }
        }
        String year = d.optString("retireYear", "");
        tvRetireLabel.setText(year.isEmpty()
                ? "RECs for Retirement for RPS Compliance Year"
                : "RECs for Retirement for RPS Compliance Year " + year);
        String num = d.optString("retireNum", "");
        tvRetireNum.setText(num.isEmpty() ? "--" : num);
        String ex = d.optString("expiring", "");
        tvExpiring.setText(ex.isEmpty() ? "Nothing expiring" : ex);
        setBadge(d.optString("bell", ""));
        if (ts > 0) {
            tvUpdated.setText("Sub Account Summary  •  Updated "
                    + new SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(new Date(ts)));
        } else {
            tvUpdated.setText("Sub Account Summary");
        }
    }

    private View tile(String label, String value, int color) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.WHITE);
        g.setCornerRadius(dp(14));
        g.setStroke(dp(1), 0xFFE0E0E0);
        t.setBackground(g);

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(12);
        l.setTextColor(0xFF757575);
        t.addView(l);

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(24);
        v.setTypeface(v.getTypeface(), android.graphics.Typeface.BOLD);
        v.setTextColor(color);
        t.addView(v);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMargins(dp(6), dp(6), dp(6), dp(6));
        t.setLayoutParams(lp);
        return t;
    }

    // ------------------------------------------------------------------ toolbar

    private void setBadge(String s) {
        badgeText = s == null ? "" : s;
        if (bellBadge != null) {
            bellBadge.setText(badgeText);
            bellBadge.setVisibility(badgeText.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private View buildBell() {
        FrameLayout f = new FrameLayout(this);
        f.setLayoutParams(new ViewGroup.LayoutParams(dp(48), dp(48)));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(tinted(R.drawable.ic_notifications, Color.WHITE));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER);
        f.addView(iv, ilp);
        bellBadge = new TextView(this);
        bellBadge.setTextColor(Color.WHITE);
        bellBadge.setTextSize(10);
        bellBadge.setGravity(Gravity.CENTER);
        bellBadge.setBackgroundResource(R.drawable.badge_bg);
        bellBadge.setPadding(dp(4), 0, dp(4), 0);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-2, dp(16), Gravity.TOP | Gravity.END);
        blp.setMargins(0, dp(6), dp(2), 0);
        f.addView(bellBadge, blp);
        f.setOnClickListener(v -> siteNav(new String[]{"Notifications"}, "Notifications"));
        setBadge(badgeText);
        return f;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu m) {
        MenuItem bell = m.add(0, 3, 0, "Notifications");
        bell.setActionView(buildBell());
        bell.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);

        MenuItem cards = m.add(0, 1, 1, "Card view");
        cards.setIcon(tinted(R.drawable.ic_view_agenda, Color.WHITE));
        cards.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);

        MenuItem webi = m.add(0, 2, 2, "Website view");
        webi.setIcon(tinted(R.drawable.ic_web, Color.WHITE));
        webi.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);

        MenuItem ref = m.add(0, 4, 3, "Refresh");
        ref.setIcon(tinted(R.drawable.ic_refresh, Color.WHITE));
        ref.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu m) {
        MenuItem cards = m.findItem(1);
        MenuItem webi = m.findItem(2);
        MenuItem ref = m.findItem(4);
        if (cards != null) cards.setVisible(screen == Screen.WEB);
        if (webi != null) webi.setVisible(screen == Screen.CARDS);
        if (ref != null) ref.setVisible(screen != Screen.CARDS);
        return super.onPrepareOptionsMenu(m);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1:
                cardTries = 99;
                openCards(false);
                return true;
            case 2:
                show(Screen.WEB);
                return true;
            case 4:
                if (screen == Screen.DASH) refreshDash();
                else web.reload();
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private void show(Screen s) {
        screen = s;
        dashRefresh.setVisibility(s == Screen.DASH ? View.VISIBLE : View.GONE);
        cardsPanel.setVisibility(s == Screen.CARDS ? View.VISIBLE : View.GONE);
        if (getSupportActionBar() != null) {
            if (s == Screen.DASH) {
                getSupportActionBar().setTitle("Dashboard");
                getSupportActionBar().setSubtitle("PREMS");
            } else {
                getSupportActionBar().setTitle(webTitle.isEmpty() ? "PREMS" : webTitle);
                getSupportActionBar().setSubtitle(s == Screen.CARDS ? "Card view" : "Website view");
            }
        }
        invalidateOptionsMenu();
    }

    // ------------------------------------------------------------------ drawer menu

    private static class Grp {
        final String title;
        final int icon;
        final String[] kids;

        Grp(String t, int i, String... k) {
            title = t;
            icon = i;
            kids = k;
        }
    }

    private void buildDrawer() {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBackgroundColor(0xFF3B8F3F);
        head.setPadding(dp(16), dp(36), dp(16), dp(16));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_logo);
        logo.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        head.addView(logo, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView t = new TextView(this);
        t.setText("PREMS\nRenewable Energy Market System");
        t.setTextColor(Color.WHITE);
        t.setTextSize(13);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1f);
        tl.setMargins(dp(12), 0, 0, 0);
        head.addView(t, tl);
        drawerContent.addView(head, new LinearLayout.LayoutParams(-1, -2));

        Grp[] groups = {
                new Grp("Dashboard", R.drawable.ic_dashboard),
                new Grp("Notifications", R.drawable.ic_notifications),
                new Grp("Registration and Contract Management", R.drawable.ic_person),
                new Grp("Import Data", R.drawable.ic_upload,
                        "Import BCQ Data",
                        "Import Meter Data",
                        "Import Gross Electricity Sale Data for On-Grid",
                        "Import FIT All Data",
                        "Import FIT RE Generator MQ",
                        "Import Monthly Net Electricity Sales for On-Grid"),
                new Grp("Renewable Energy Certificate", R.drawable.ic_description, "Summary", "Transactions"),
                new Grp("REC Standing Order", R.drawable.ic_book),
                new Grp("REC Transfer", R.drawable.ic_swap),
                new Grp("Bulletin Board", R.drawable.ic_board),
                new Grp("Renewable Portfolio Standards", R.drawable.ic_assignment),
        };

        for (Grp g : groups) addGroup(g);

        View div = new View(this);
        div.setBackgroundColor(0xFFE0E0E0);
        drawerContent.addView(div, new LinearLayout.LayoutParams(-1, dp(1)));
        LinearLayout out = menuRow("Sign out", R.drawable.ic_logout, false);
        out.setOnClickListener(v -> signOut());
        drawerContent.addView(out);
    }

    private LinearLayout menuRow(String title, int icon, boolean chevron) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        row.setBackgroundResource(android.R.drawable.list_selector_background);
        ImageView ic = new ImageView(this);
        ic.setImageResource(icon);
        ic.setColorFilter(0xFF546E7A, PorterDuff.Mode.SRC_IN);
        row.addView(ic, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(15);
        tv.setTextColor(0xFF212121);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMargins(dp(16), 0, dp(8), 0);
        row.addView(tv, lp);
        if (chevron) {
            ImageView ch = new ImageView(this);
            ch.setImageResource(R.drawable.ic_chevron_down);
            ch.setColorFilter(0xFF757575, PorterDuff.Mode.SRC_IN);
            ch.setTag("chev");
            row.addView(ch, new LinearLayout.LayoutParams(dp(24), dp(24)));
        }
        return row;
    }

    private void addGroup(final Grp g) {
        final LinearLayout row = menuRow(g.title, g.icon, g.kids.length > 0);
        drawerContent.addView(row);

        if (g.kids.length == 0) {
            row.setOnClickListener(v -> {
                drawer.closeDrawers();
                if (g.title.equals("Dashboard")) {
                    goDashboard();
                } else {
                    siteNav(new String[]{g.title}, g.title);
                }
            });
            return;
        }

        final LinearLayout kids = new LinearLayout(this);
        kids.setOrientation(LinearLayout.VERTICAL);
        kids.setVisibility(View.GONE);
        kids.setBackgroundColor(0xFFF7F7F7);
        for (final String k : g.kids) {
            TextView tv = new TextView(this);
            tv.setText(k);
            tv.setTextSize(14);
            tv.setTextColor(0xFF424242);
            tv.setPadding(dp(56), dp(12), dp(16), dp(12));
            tv.setOnClickListener(v -> {
                drawer.closeDrawers();
                siteNav(new String[]{g.title, k}, k);
            });
            kids.addView(tv, new LinearLayout.LayoutParams(-1, -2));
        }
        drawerContent.addView(kids);

        row.setOnClickListener(v -> {
            boolean open = kids.getVisibility() == View.VISIBLE;
            kids.setVisibility(open ? View.GONE : View.VISIBLE);
            View chev = row.findViewWithTag("chev");
            if (chev != null) chev.setRotation(open ? 0f : 180f);
        });
    }

    /** Opens a page of the real PREMS site by clicking through its own menu. */
    private void siteNav(String[] path, String title) {
        webTitle = title;
        show(Screen.WEB);
        JSONArray arr = new JSONArray();
        for (String p : path) arr.put(p);
        js("__prems.menu(" + arr.toString() + ")", null);
        String last = path[path.length - 1];
        if (last.equals("Summary") || last.equals("Transactions")) {
            cardTries = 0;
            h.postDelayed(() -> openCards(true), 2500);
        }
    }

    // ------------------------------------------------------------------ card view

    private static class Row {
        String title = "";
        final List<String[]> kv = new ArrayList<>();
        String hay = "";
    }

    private class CardAdapter extends RecyclerView.Adapter<CardAdapter.VH> {
        List<Row> all = new ArrayList<>();
        List<Row> shown = new ArrayList<>();

        void set(List<Row> r) {
            all = r;
            filter(cardSearch == null || cardSearch.getText() == null ? "" : cardSearch.getText().toString());
        }

        void filter(String q) {
            String s = q.toLowerCase(Locale.ROOT).trim();
            shown = new ArrayList<>();
            for (Row r : all) if (s.isEmpty() || r.hay.contains(s)) shown.add(r);
            notifyDataSetChanged();
        }

        class VH extends RecyclerView.ViewHolder {
            final TextView title;
            final LinearLayout body;

            VH(View v, TextView t, LinearLayout b) {
                super(v);
                title = t;
                body = b;
            }
        }

        @Override
        public VH onCreateViewHolder(ViewGroup p, int type) {
            LinearLayout c = new LinearLayout(MainActivity.this);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setPadding(dp(16), dp(14), dp(16), dp(14));
            GradientDrawable g = new GradientDrawable();
            g.setColor(Color.WHITE);
            g.setCornerRadius(dp(14));
            g.setStroke(dp(1), 0xFFE0E0E0);
            c.setBackground(g);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(-1, -2);
            lp.setMargins(dp(12), dp(6), dp(12), dp(6));
            c.setLayoutParams(lp);

            TextView t = new TextView(MainActivity.this);
            t.setTextSize(15);
            t.setTextColor(GREEN);
            t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
            c.addView(t);

            LinearLayout b = new LinearLayout(MainActivity.this);
            b.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
            bl.setMargins(0, dp(8), 0, 0);
            c.addView(b, bl);
            return new VH(c, t, b);
        }

        @Override
        public void onBindViewHolder(VH vh, int pos) {
            Row r = shown.get(pos);
            vh.title.setText(r.title);
            vh.body.removeAllViews();
            for (String[] kv : r.kv) {
                LinearLayout line = new LinearLayout(MainActivity.this);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.setPadding(0, dp(3), 0, dp(3));
                TextView k = new TextView(MainActivity.this);
                k.setText(kv[0]);
                k.setTextSize(12);
                k.setTextColor(0xFF757575);
                line.addView(k, new LinearLayout.LayoutParams(0, -2, 0.42f));
                TextView v = new TextView(MainActivity.this);
                v.setText(kv[1]);
                v.setTextSize(13);
                v.setTextColor(0xFF212121);
                line.addView(v, new LinearLayout.LayoutParams(0, -2, 0.58f));
                vh.body.addView(line);
            }
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }
    }

    private void setupCards() {
        cardList.setLayoutManager(new LinearLayoutManager(this));
        cardList.setAdapter(cardAdapter);
        cardSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                cardAdapter.filter(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        MaterialButton prev = findViewById(R.id.btnPrev);
        MaterialButton next = findViewById(R.id.btnNext);
        prev.setOnClickListener(v -> changePage(-1));
        next.setOnClickListener(v -> changePage(1));
    }

    private void changePage(int dir) {
        js("__prems.page(" + dir + ")", o -> {
            if (o == null || !"ok".equals(o.optString("r"))) {
                toast(dir > 0 ? "No next page" : "No previous page");
                return;
            }
            cardTries = 99;
            h.postDelayed(() -> openCards(false), 1300);
        });
    }

    private void openCards(boolean auto) {
        js("__prems.table()", o -> {
            JSONArray rows = o == null ? null : o.optJSONArray("rows");
            if (o == null || !o.optBoolean("ok") || rows == null || rows.length() == 0) {
                if (auto) {
                    if (screen == Screen.WEB && ++cardTries < 8) {
                        h.postDelayed(() -> openCards(true), 1000);
                    }
                } else {
                    toast("No table found on this page");
                }
                return;
            }
            JSONArray heads = o.optJSONArray("heads");
            List<Row> list = new ArrayList<>();
            int hn = heads == null ? 0 : heads.length();
            for (int i = 0; i < rows.length(); i++) {
                JSONArray cells = rows.optJSONArray(i);
                if (cells == null) continue;
                int off = Math.max(0, cells.length() - hn);
                Row r = new Row();
                StringBuilder hay = new StringBuilder();
                for (int j = 0; j < hn; j++) {
                    int idx = j + off;
                    if (idx >= cells.length()) break;
                    String hd = heads.optString(j, "").trim();
                    String val = cells.optString(idx, "").trim();
                    if (hd.isEmpty() || val.isEmpty()) continue;
                    hay.append(val).append(' ');
                    if (r.title.isEmpty()) r.title = val;
                    else r.kv.add(new String[]{hd, val});
                }
                if (r.title.isEmpty()) continue;
                r.hay = hay.toString().toLowerCase(Locale.ROOT);
                list.add(r);
            }
            cardAdapter.set(list);
            String total = o.optString("total", "");
            cardInfo.setText(list.size() + " shown on this page"
                    + (total.isEmpty() ? "" : "  •  " + total + " total"));
            show(Screen.CARDS);
        });
    }
}
