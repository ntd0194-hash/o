package com.trinhduyet;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/**
 * Trình duyệt nhẹ dựa trên WebView: tối đa 2 tab, chặn quảng cáo, lưu lịch sử,
 * giao diện tối, kéo xuống để tải lại, chế độ nhẹ, chạm để chặn quảng cáo.
 * Bản 2: tự bỏ tab nền khi thiếu RAM, nút mở trình phát khi trang có video dài (>= 5 phút).
 */
public class MainActivity extends Activity {

    private static final String HOME = "https://www.google.com";
    private static final int MAX_TABS = 2;
    private static final long POPUP_WAIT_MS = 3000;
    private static final int BG = 0xFF121212;
    private static final int BAR = 0xFF1E1E1E;
    private static final int FIELD = 0xFF2B2B2B;
    private static final int TEXT = 0xFFEEEEEE;

    /** Còn ít hơn (ngưỡng hệ thống + số này) RAM trống thì coi là thiếu RAM. Chỉnh nếu muốn nhạy hơn. */
    private static final long MEM_MARGIN = 96L * 1024 * 1024;
    private static final long MEM_CHECK_MS = 10000;

    /**
     * Tìm thứ nằm dưới ngón tay (tỉ lệ fx, fy so với khung nhìn): nhớ phần tử cần ẩn và trả về
     * các địa chỉ liên quan (iframe, video, ảnh, link).
     */
    private static final String PICK_JS =
            "(function(fx,fy){var vv=window.visualViewport;"
                    + "var x=vv?vv.offsetLeft+fx*vv.width:fx*innerWidth;"
                    + "var y=vv?vv.offsetTop+fy*vv.height:fy*innerHeight;"
                    + "var e=document.elementFromPoint(x,y);"
                    + "if(!e||e===document.body||e===document.documentElement)return null;"
                    + "var u=[];function add(n){if(!n||!n.tagName)return;"
                    + "[n.currentSrc,n.src,n.href,n.data].forEach(function(s){"
                    + "if(typeof s==='string'&&/^https?:/i.test(s)&&u.indexOf(s)<0)u.push(s);});}"
                    + "add(e);var c=e.querySelectorAll('iframe,video,source,img,a,embed,object');"
                    + "for(var i=0;i<c.length&&i<30;i++)add(c[i]);"
                    + "var box=e,p=e;while(p&&p!==document.body&&p!==document.documentElement){"
                    + "if(p.tagName==='A')add(p);"
                    + "if(getComputedStyle(p).position==='fixed')box=p;p=p.parentElement;}"
                    + "window.__tdpick=box;return {urls:u};})";
    private static final String HIDE_JS =
            "(function(){var e=window.__tdpick;if(!e)return;window.__tdpick=null;"
                    + "var v=e.tagName==='VIDEO'?[e]:e.querySelectorAll('video');"
                    + "for(var i=0;i<v.length;i++){try{v[i].pause();v[i].muted=true;}catch(x){}}"
                    + "e.style.setProperty('display','none','important');})();";

    /** Báo về app khi trang có thẻ video dài hơn 300 giây (chỉ khung chính của trang). */
    private static final String VIDEO_JS =
            "(function(){if(window.__tdvInit)return;window.__tdvInit=1;"
                    + "function scan(){try{var a=document.getElementsByTagName('video');"
                    + "for(var i=0;i<a.length;i++){var v=a[i],d=v.duration;"
                    + "if(isFinite(d)&&d>300){__tdv.found(d,v.currentSrc||v.src||'',v.currentTime||0);}}}"
                    + "catch(e){}}"
                    + "['loadedmetadata','durationchange','play'].forEach(function(n){"
                    + "document.addEventListener(n,scan,true);});"
                    + "var k=0,t=setInterval(function(){scan();if(++k>=12)clearInterval(t);},3000);"
                    + "scan();})();";

    private static final class Tab {
        WebView web;            // null khi tab nền bị bỏ để giải phóng RAM
        String title = "";
        volatile String url = "";
        boolean pending; // chưa tải (tab khôi phục / tab bị bỏ, tải lại khi mở tab đó)
        boolean held;    // vừa bị văng: chờ người dùng bấm mới tải
        Bundle state;    // lịch sử tiến/lùi, giữ lại khi giải phóng trang để mở trình phát
        VideoSniffer sniffer;
    }

    private final ArrayList<Tab> tabs = new ArrayList<>();
    private int cur = 0;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private SharedPreferences prefs;
    private AdBlock adBlock;
    private String cosmeticJs = "";
    private History history;
    private volatile boolean adBlockOn;
    private boolean images;
    private boolean javaScript;
    private boolean desktop;
    private boolean autoDiscard;
    private boolean resumed;
    private String defaultUA;
    private volatile String activeUA = "";

    private FrameLayout root, webHolder, fullscreenHolder;
    private EditText addr;
    private TextView tabsBtn, pullHint, playerBtn, pickBar, heldView;
    private ProgressBar progress;

    private View customView;
    private WebChromeClient.CustomViewCallback customCb;
    private AlertDialog popupDlg;
    private WebView popupProbe;   // WebView ẩn lấy địa chỉ popup, tối đa 1 cái
    private boolean picking;      // đang chờ chạm vào quảng cáo
    private boolean measuring;    // đang đo video
    private boolean released;     // trang hiện tại đã giải phóng để mở trình phát

    // ================================================================= vòng đời

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("br", MODE_PRIVATE);
        adBlock = new AdBlock(getFilesDir());
        history = new History(getFilesDir());
        try {
            adBlock.loadHosts(getAssets().open("hostsvn.bin"));
        } catch (java.io.IOException ignored) {
            // thiếu file danh sách: vẫn dùng danh sách cơ bản
        }
        cosmeticJs = readAsset("cosmetic.js");
        adBlockOn = prefs.getBoolean("adblock", true);
        images = prefs.getBoolean("images", true);
        javaScript = prefs.getBoolean("js", true);
        desktop = prefs.getBoolean("desktop", false);
        autoDiscard = prefs.getBoolean("autodiscard", true);
        defaultUA = WebSettings.getDefaultUserAgent(this).replace("; wv)", ")");

        buildUi();
        CookieManager.getInstance().setAcceptCookie(true);
        blockServiceWorkers();
        // "fg" còn bật nghĩa là lần trước app tắt đột ngột khi đang hiển thị
        boolean crashed = prefs.getBoolean("fg", false);
        prefs.edit().putBoolean("fg", false).apply();
        restoreTabs(crashed);
        // Mở lại từ danh sách gần đây thì không tải lại link cũ trong intent
        boolean old = savedInstanceState != null
                || (getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0;
        if (!old) handleIntent(getIntent());
    }

    private String readAsset(String name) {
        try (java.io.InputStream in = getAssets().open(name)) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } catch (java.io.IOException e) {
            return "";
        }
    }

    /** Yêu cầu mạng của service worker không đi qua WebViewClient nên phải chặn riêng. */
    private void blockServiceWorkers() {
        ServiceWorkerController.getInstance().setServiceWorkerClient(new ServiceWorkerClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebResourceRequest req) {
                if (adBlock.isBlocked(req.getUrl().getHost(), adBlockOn)) return empty();
                return adBlockOn && AdBlock.blockedPath(req.getUrl().getPath()) ? empty() : null;
            }
        });
    }

    private static WebResourceResponse empty() {
        return new WebResourceResponse("text/plain", "UTF-8",
                new ByteArrayInputStream(new byte[0]));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        Uri d = intent.getData();
        if (d != null && d.getScheme() != null
                && (d.getScheme().equals("http") || d.getScheme().equals("https"))) {
            loadInCurrent(d.toString());
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        ui.removeCallbacks(memTick);
        prefs.edit().putBoolean("fg", false).apply();
        saveTabs();
        Tab t = current();
        if (t != null && t.web != null) t.web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        prefs.edit().putBoolean("fg", true).apply();
        if (released) reloadReleased();
        Tab t = current();
        if (t != null && t.web != null) t.web.onResume();
        ui.removeCallbacks(memTick);
        ui.postDelayed(memTick, MEM_CHECK_MS);
        updatePlayerButton();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        exitFullscreen();
        closeProbe(popupProbe);
        for (Tab t : tabs) {
            if (t.web == null) continue;
            webHolder.removeView(t.web);
            t.web.destroy();
        }
        tabs.clear();
        super.onDestroy();
    }

    // ================================================================= thiếu RAM: bỏ tab nền

    private final Runnable memTick = new Runnable() {
        @Override
        public void run() {
            checkMemory();
            ui.postDelayed(this, MEM_CHECK_MS);
        }
    };

    private final Runnable memNow = new Runnable() {
        @Override
        public void run() {
            checkMemory();
        }
    };

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // Hệ thống báo thiếu RAM (UI_HIDDEN chỉ nghĩa là app bị ẩn, không tính)
        if (autoDiscard && level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
                && level != ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            discardBackground();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        if (autoDiscard) discardBackground();
    }

    private void checkMemory() {
        if (!autoDiscard || tabs.size() < 2) return;
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        if (mi.lowMemory || mi.availMem < mi.threshold + MEM_MARGIN) discardBackground();
    }

    /** Bỏ mọi tab nền: hủy WebView, giữ lại địa chỉ + tiêu đề, mở lại tab đó thì tải lại trang. */
    private void discardBackground() {
        boolean any = false;
        for (Tab t : tabs) {
            if (discardTab(t)) any = true;
        }
        if (any && resumed) toast("Đã giải phóng tab nền vì thiếu RAM");
    }

    private boolean discardTab(Tab t) {
        if (t == null || t.web == null || t == current()) return false;
        final WebView old = t.web;
        try {
            String u = old.getUrl();
            if (u != null && !u.isEmpty() && !u.equals("about:blank")) t.url = u;
        } catch (Throwable ignored) {
            // WebView đã hỏng, dùng địa chỉ đã lưu
        }
        webHolder.removeView(old);
        t.web = null;
        t.pending = true;
        t.sniffer.reset();
        ui.post(new Runnable() {
            @Override
            public void run() {
                old.stopLoading();
                old.destroy();
            }
        });
        return true;
    }

    @Override
    public void onBackPressed() {
        if (customView != null) {
            exitFullscreen();
            return;
        }
        if (picking) {
            setPicking(false);
            return;
        }
        Tab t = current();
        if (t != null && t.web != null && t.web.canGoBack()) {
            t.web.goBack();
        } else {
            finish();
        }
    }

    // ================================================================= giao diện

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(8));
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        // ---- thanh trên: [số tab] [địa chỉ] [menu]
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(BAR);
        bar.setPadding(dp(6), dp(4), dp(6), dp(4));

        tabsBtn = new TextView(this);
        tabsBtn.setText("1/1");
        tabsBtn.setTextColor(TEXT);
        tabsBtn.setTextSize(14);
        tabsBtn.setGravity(Gravity.CENTER);
        tabsBtn.setBackground(rounded(FIELD, 0xFF666666));
        tabsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTabs();
            }
        });
        bar.addView(tabsBtn, new LinearLayout.LayoutParams(dp(46), dp(38)));

        addr = new EditText(this);
        addr.setSingleLine(true);
        addr.setHint("Tìm Google hoặc nhập địa chỉ");
        addr.setHintTextColor(0xFF888888);
        addr.setTextColor(TEXT);
        addr.setTextSize(15);
        addr.setBackground(rounded(FIELD, 0));
        addr.setPadding(dp(10), 0, dp(10), 0);
        addr.setSelectAllOnFocus(true);
        addr.setImeOptions(EditorInfo.IME_ACTION_GO);
        addr.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        addr.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent ev) {
                boolean enter = ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && ev.getAction() == KeyEvent.ACTION_DOWN;
                if (actionId == EditorInfo.IME_ACTION_GO || enter) {
                    go(addr.getText().toString());
                    return true;
                }
                return false;
            }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, dp(38), 1f);
        alp.leftMargin = dp(6);
        alp.rightMargin = dp(6);
        bar.addView(addr, alp);

        TextView menuBtn = new TextView(this);
        menuBtn.setText("⋮");
        menuBtn.setTextColor(TEXT);
        menuBtn.setTextSize(24);
        menuBtn.setGravity(Gravity.CENTER);
        menuBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMenu();
            }
        });
        bar.addView(menuBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));

        col.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- thanh tiến trình mỏng
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.INVISIBLE);
        progress.getProgressDrawable().setColorFilter(0xFF8AB4F8, PorterDuff.Mode.SRC_IN);
        col.addView(progress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        // ---- vùng chứa trang web
        webHolder = new FrameLayout(this);
        webHolder.setBackgroundColor(BG);
        col.addView(webHolder, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- thông báo sau khi văng: bấm mới tải lại trang
        heldView = new TextView(this);
        heldView.setTextColor(TEXT);
        heldView.setTextSize(15);
        heldView.setGravity(Gravity.CENTER);
        heldView.setPadding(dp(24), dp(24), dp(24), dp(24));
        heldView.setBackgroundColor(BG);
        heldView.setVisibility(View.GONE);
        heldView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Tab t = current();
                if (t != null) loadInCurrent(t.url);
            }
        });
        FrameLayout.LayoutParams hvp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        hvp.topMargin = dp(49);
        root.addView(heldView, hvp);

        // ---- thanh hướng dẫn khi đang chọn quảng cáo
        pickBar = new TextView(this);
        pickBar.setText("Chạm vào quảng cáo cần chặn  ·  Bấm đây để hủy");
        pickBar.setTextColor(0xFF000000);
        pickBar.setTextSize(14);
        pickBar.setGravity(Gravity.CENTER);
        pickBar.setPadding(dp(12), dp(10), dp(12), dp(10));
        pickBar.setBackgroundColor(0xFF8AB4F8);
        pickBar.setVisibility(View.GONE);
        pickBar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setPicking(false);
            }
        });
        // Đè lên thanh địa chỉ để không che mất quảng cáo trong trang
        root.addView(pickBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(49), Gravity.TOP));

        // ---- gợi ý kéo để tải lại
        pullHint = new TextView(this);
        pullHint.setText("Thả để tải lại trang");
        pullHint.setTextColor(TEXT);
        pullHint.setTextSize(14);
        pullHint.setPadding(dp(16), dp(8), dp(16), dp(8));
        pullHint.setBackground(rounded(0xE6333333, 0));
        pullHint.setVisibility(View.GONE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        plp.topMargin = dp(110);
        root.addView(pullHint, plp);

        // ---- nút mở trình phát (hiện khi phát hiện video dài >= 5 phút)
        playerBtn = new TextView(this);
        playerBtn.setText("▶  Mở trình phát");
        playerBtn.setTextColor(0xFF8AB4F8);
        playerBtn.setTextSize(14);
        playerBtn.setGravity(Gravity.CENTER);
        playerBtn.setPadding(dp(16), dp(10), dp(16), dp(10));
        playerBtn.setBackground(rounded(0xF22B2B2B, 0xFF8AB4F8));
        playerBtn.setVisibility(View.GONE);
        playerBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPlayer(false);
            }
        });
        FrameLayout.LayoutParams pblp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        pblp.rightMargin = dp(16);
        pblp.bottomMargin = dp(24);
        root.addView(playerBtn, pblp);

        // ---- lớp toàn màn hình cho video
        fullscreenHolder = new FrameLayout(this);
        fullscreenHolder.setBackgroundColor(0xFF000000);
        fullscreenHolder.setVisibility(View.GONE);
        root.addView(fullscreenHolder, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void setProgressUi(int p) {
        if (p >= 100 || p <= 0) {
            progress.setVisibility(View.INVISIBLE);
        } else {
            progress.setProgress(p);
            progress.setVisibility(View.VISIBLE);
        }
    }

    private void updateAddr(String url) {
        if (addr.hasFocus()) return;
        addr.setText(url == null ? "" : url.replaceFirst("^https://", ""));
    }

    // ================================================================= thanh địa chỉ

    private void go(String input) {
        String u = normalize(input);
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(addr.getWindowToken(), 0);
        addr.clearFocus();
        webHolder.requestFocus();
        if (u != null) loadInCurrent(u);
    }

    private static String normalize(String input) {
        if (input == null) return null;
        String s = input.trim();
        if (s.isEmpty()) return null;
        if (s.startsWith("http://") || s.startsWith("https://")) return s;
        if (s.indexOf(' ') < 0 && s.indexOf('.') > 0 && !s.endsWith(".")) {
            return "https://" + s;
        }
        try {
            return "https://www.google.com/search?q=" + URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return null;
        }
    }

    private void loadInCurrent(String url) {
        Tab t = current();
        if (t == null || url == null || url.isEmpty()) return;
        if (adBlock.isBlocked(Uri.parse(url).getHost(), adBlockOn)) {
            toast("Trang này nằm trong danh sách chặn");
            return;
        }
        setPicking(false);
        if (t.web == null) attachWeb(t);
        t.pending = false;
        t.held = false;
        t.state = null;
        t.url = url;
        updateHeld();
        saveTabs();
        t.web.loadUrl(url);
    }

    private void updateHeld() {
        Tab t = current();
        boolean show = t != null && t.held;
        if (show) {
            heldView.setText("Trang này vừa bị đóng đột ngột (thường do thiếu bộ nhớ):\n\n" + t.url
                    + "\n\nBấm vào đây để tải lại.");
        }
        heldView.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /** Tạo lại WebView cho tab đã bị bỏ (chưa tải trang). */
    private void attachWeb(Tab t) {
        t.web = createWebView(t);
        webHolder.addView(t.web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        t.web.setVisibility(t == current() ? View.VISIBLE : View.GONE);
    }

    // ================================================================= tab

    private Tab current() {
        return (cur >= 0 && cur < tabs.size()) ? tabs.get(cur) : null;
    }

    private Tab createTab(String url, boolean load) {
        final Tab t = new Tab();
        t.sniffer = new VideoSniffer(new VideoSniffer.Listener() {
            @Override
            public void onChanged() {
                if (current() == t) updatePlayerButton();
            }
        });
        t.web = createWebView(t);
        tabs.add(t);
        webHolder.addView(t.web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (url != null) {
            t.url = url;
            if (load) {
                t.web.loadUrl(url);
            } else {
                t.pending = true;
            }
        }
        return t;
    }

    private void switchTo(int index) {
        if (index < 0 || index >= tabs.size()) return;
        setPicking(false);
        cur = index;
        for (int k = 0; k < tabs.size(); k++) {
            Tab t = tabs.get(k);
            if (k == cur) {
                if (t.web == null) attachWeb(t); // tab đã bị bỏ: tạo lại WebView
                t.web.setVisibility(View.VISIBLE);
                t.web.onResume();
                if (t.pending && !t.held) {
                    t.pending = false;
                    t.web.loadUrl(t.url);
                }
            } else if (t.web != null) {
                t.web.setVisibility(View.GONE);
                t.web.onPause();
            }
        }
        Tab c = current();
        updateAddr(c.url);
        tabsBtn.setText((cur + 1) + "/" + tabs.size());
        setProgressUi(c.web.getProgress());
        updatePlayerButton();
        updateHeld();
        saveTabs();
    }

    private void openNewTab(String url) {
        if (tabs.size() < MAX_TABS) {
            createTab(url, true);
            switchTo(tabs.size() - 1);
            // Kiểm tra RAM sau khi trang mới bắt đầu tải
            ui.removeCallbacks(memNow);
            ui.postDelayed(memNow, 4000);
        } else {
            askReplace(url);
        }
    }

    private void askReplace(final String url) {
        String[] names = new String[tabs.size()];
        for (int k = 0; k < names.length; k++) names[k] = tabLabel(k);
        new AlertDialog.Builder(this)
                .setTitle("Đã mở 2 tab. Đóng tab nào để mở trang mới?")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dlg, int which) {
                        tabs.get(which).held = false;
                        replaceWebView(tabs.get(which), url);
                        switchTo(which);
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void closeTab(int index) {
        if (tabs.size() <= 1) {
            loadInCurrent(HOME);
            return;
        }
        Tab t = tabs.remove(index);
        if (t.web != null) {
            webHolder.removeView(t.web);
            t.web.stopLoading();
            t.web.destroy();
        }
        switchTo(0);
    }

    private String tabLabel(int k) {
        Tab t = tabs.get(k);
        String s = !t.title.isEmpty() ? t.title : (!t.url.isEmpty() ? t.url : "Tab trống");
        if (s.length() > 40) s = s.substring(0, 40) + "…";
        if (t.web == null) s += "  (ngủ)";
        return s;
    }

    private void showTabs() {
        String[] names = new String[tabs.size()];
        for (int k = 0; k < names.length; k++) {
            names[k] = (k == cur ? "● " : "○ ") + tabLabel(k);
        }
        new AlertDialog.Builder(this)
                .setTitle("Tab (tối đa 2)")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dlg, int which) {
                        switchTo(which);
                    }
                })
                .setNeutralButton("Tab mới", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dlg, int which) {
                        openNewTab(HOME);
                    }
                })
                .setNegativeButton("Đóng tab này", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dlg, int which) {
                        closeTab(cur);
                    }
                })
                .show();
    }

    /** Thay WebView của một tab bằng cái mới (dùng khi thay tab hoặc khi tiến trình web bị hệ thống tắt). */
    private void replaceWebView(Tab t, String url) {
        final WebView old = t.web;
        if (old != null) {
            webHolder.removeView(old);
            ui.post(new Runnable() {
                @Override
                public void run() {
                    old.destroy();
                }
            });
        }
        t.sniffer.reset();
        t.state = null;
        t.web = createWebView(t);
        t.title = "";
        t.url = url == null ? "" : url;
        t.pending = false;
        webHolder.addView(t.web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        t.web.setVisibility(t == current() ? View.VISIBLE : View.GONE);
        if (url != null && !url.isEmpty()) t.web.loadUrl(url);
    }

    private void saveTabs() {
        if (tabs.isEmpty()) return;
        SharedPreferences.Editor e = prefs.edit();
        e.putInt("n", tabs.size());
        e.putInt("cur", cur);
        for (int k = 0; k < tabs.size(); k++) {
            Tab t = tabs.get(k);
            String u = t.url;
            if ((u == null || u.isEmpty()) && t.web != null && t.web.getUrl() != null) {
                u = t.web.getUrl();
            }
            e.putString("t" + k, u == null ? "" : u);
            e.putBoolean("h" + k, t.held);
        }
        e.apply();
    }

    private void restoreTabs(boolean crashed) {
        int n = prefs.getInt("n", 0);
        int c = prefs.getInt("cur", 0);
        if (n < 1 || n > MAX_TABS) {
            createTab(HOME, true);
            switchTo(0);
            return;
        }
        for (int k = 0; k < n; k++) {
            String u = prefs.getString("t" + k, HOME);
            if (u == null || u.isEmpty()) u = HOME;
            createTab(u, false).held = prefs.getBoolean("h" + k, false);
        }
        int open = c >= 0 && c < n ? c : 0;
        if (crashed) tabs.get(open).held = true; // chưa tải lại trang vừa làm văng
        switchTo(open);
        // Tab nền vừa khôi phục chưa có nội dung: không giữ WebView rỗng, mở tab đó mới tạo lại
        for (Tab t : tabs) discardTab(t);
    }

    // ================================================================= WebView

    @SuppressLint("SetJavaScriptEnabled")
    private WebView createWebView(Tab tab) {
        WebView w = new WebView(this);
        w.setBackgroundColor(BG);
        WebSettings s = w.getSettings();
        applyLight(s);
        s.setDomStorageEnabled(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setGeolocationEnabled(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        applyUA(w);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        w.setWebViewClient(new TabClient(tab));
        w.setWebChromeClient(new TabChrome(tab));
        w.addJavascriptInterface(new VideoBridge(tab), "__tdv");
        attachPull(w);
        return w;
    }

    /** Cầu nối nhận báo cáo "trang có video dài" từ script. Chỉ có một hàm, chỉ nhận số và chuỗi. */
    private final class VideoBridge {
        private final Tab tab;

        VideoBridge(Tab tab) {
            this.tab = tab;
        }

        @JavascriptInterface
        public void found(final double durSec, String src, final double posSec) {
            final String s = src == null ? "" : src;
            ui.post(new Runnable() {
                @Override
                public void run() {
                    tab.sniffer.hint(durSec, s, posSec, tab.url);
                }
            });
        }
    }

    private void applyUA(WebView w) {
        String ua = defaultUA;
        if (desktop) {
            ua = ua.replaceAll("\\(Linux; Android[^)]*\\)", "(X11; Linux x86_64)")
                    .replace(" Mobile", "")
                    .replaceAll("Version/\\d+\\.\\d+ ", "");
        }
        w.getSettings().setUserAgentString(ua);
        activeUA = ua;
    }

    private void applyLight(WebSettings s) {
        s.setJavaScriptEnabled(javaScript);
        s.setLoadsImagesAutomatically(images);
        s.setBlockNetworkImage(!images);
    }

    /** Kéo trang xuống khi đang ở đầu trang để tải lại. Không chặn thao tác của trang. */
    @SuppressLint("ClickableViewAccessibility")
    private void attachPull(final WebView w) {
        w.setOnTouchListener(new View.OnTouchListener() {
            private float startY;
            private boolean armed, passed;

            private boolean pickGesture;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                // Đang chọn quảng cáo: giữ lại cả cử chỉ, không cho trang nhận (tránh bật popup)
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) pickGesture = picking;
                if (pickGesture) {
                    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        startY = e.getY();
                    } else if (e.getActionMasked() == MotionEvent.ACTION_UP && picking
                            && Math.abs(e.getY() - startY) < dp(12)) {
                        pickAt(w, e.getX() / w.getWidth(), e.getY() / w.getHeight());
                    }
                    return true;
                }
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        armed = !v.canScrollVertically(-1);
                        startY = e.getY();
                        passed = false;
                        break;
                    case MotionEvent.ACTION_POINTER_DOWN:
                        armed = false;
                        setHint(false);
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (armed) {
                            float dy = e.getY() - startY;
                            if (dy < -dp(10)) {
                                armed = false;
                                passed = false;
                                setHint(false);
                            } else {
                                boolean p = dy > dp(120);
                                if (p != passed) {
                                    passed = p;
                                    setHint(p);
                                }
                            }
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                        if (armed && passed) w.reload();
                        armed = false;
                        passed = false;
                        setHint(false);
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        armed = false;
                        passed = false;
                        setHint(false);
                        break;
                    default:
                        break;
                }
                return false;
            }

            private void setHint(boolean show) {
                pullHint.setVisibility(show ? View.VISIBLE : View.GONE);
            }
        });
    }

    private final class TabClient extends WebViewClient {
        private final Tab tab;

        TabClient(Tab tab) {
            this.tab = tab;
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
            if (adBlock.isBlocked(req.getUrl().getHost(), adBlockOn)) return empty();
            if (adBlockOn && !req.isForMainFrame() && AdBlock.blockedPath(req.getUrl().getPath())) {
                return empty();
            }
            // Ghi nhận link video (mp4, m3u8...) để đo độ dài, kể cả video nằm trong iframe
            if (!req.isForMainFrame() && "GET".equals(req.getMethod())) {
                String ref = req.getRequestHeaders().get("Referer");
                if (ref == null || ref.isEmpty()) ref = tab.url;
                tab.sniffer.onRequest(req.getUrl().toString(), req.getUrl().getPath(), ref);
            }
            return null;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            String sc = u.getScheme();
            if (sc == null) return true;
            sc = sc.toLowerCase(Locale.ROOT);
            if (sc.equals("http") || sc.equals("https")) {
                return adBlock.isBlocked(u.getHost(), adBlockOn);
            }
            // about:, data:, blob:, javascript: cho WebView tự xử lý; còn lại (intent:, market:...) chặn
            return !(sc.equals("about") || sc.equals("data") || sc.equals("blob")
                    || sc.equals("javascript"));
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            tab.url = url;
            if (adBlockOn && !cosmeticJs.isEmpty()) view.evaluateJavascript(cosmeticJs, null);
            tab.sniffer.reset(); // trang mới: bỏ kết quả phát hiện video của trang cũ
            if (current() == tab) {
                updateAddr(url);
                updatePlayerButton();
            }
            saveTabs(); // lưu ngay, để văng giữa chừng vẫn còn địa chỉ
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
            // Trang đổi địa chỉ mà không tải lại (SPA)
            if (tab.web == view && url != null && url.startsWith("http") && !url.equals(tab.url)) {
                tab.url = url;
                if (current() == tab) updateAddr(url);
                saveTabs();
            }
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            tab.url = url;
            String title = view.getTitle();
            tab.title = title == null ? "" : title;
            if (current() == tab) updateAddr(url);
            view.evaluateJavascript(VIDEO_JS, null);
            if (adBlockOn && !cosmeticJs.isEmpty()) view.evaluateJavascript(cosmeticJs, null);
            history.add(url, tab.title);
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            // Máy ít RAM: hệ thống có thể tắt tiến trình web. Không để app sập, cũng không tự
            // tải lại trang vừa gây văng.
            if (tab.web != view) return true; // WebView cũ đã được thay
            if (tab == current()) {
                exitFullscreen();
                setPicking(false);
                String url = tab.url;
                String title = tab.title;
                replaceWebView(tab, null);
                tab.url = url;
                tab.title = title;
                tab.pending = true;
                tab.held = true;
                setProgressUi(0);
                updatePlayerButton();
                updateHeld();
                saveTabs();
            } else {
                discardTab(tab); // tab nền: để ngủ, mở lại tab đó mới tải
            }
            return true;
        }
    }

    private final class TabChrome extends WebChromeClient {
        private final Tab tab;

        TabChrome(Tab tab) {
            this.tab = tab;
        }

        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            if (current() == tab) setProgressUi(newProgress);
        }

        @Override
        public void onReceivedTitle(WebView view, String title) {
            tab.title = title == null ? "" : title;
        }

        @Override
        public void onShowCustomView(View view, CustomViewCallback callback) {
            enterFullscreen(view, callback);
        }

        @Override
        public void onHideCustomView() {
            exitFullscreen();
        }

        @Override
        public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture,
                                      Message resultMsg) {
            // Popup không do người dùng bấm, hoặc đang xử lý một popup khác: chặn luôn
            if (!isUserGesture || popupProbe != null
                    || (popupDlg != null && popupDlg.isShowing())) {
                return false;
            }
            WebView probe = createProbe(tab);
            popupProbe = probe;
            WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
            transport.setWebView(probe);
            resultMsg.sendToTarget();
            return true;
        }
    }

    /** WebView ẩn chỉ để biết popup muốn mở địa chỉ nào: không chạy script, không tải gì. */
    private WebView createProbe(final Tab opener) {
        final WebView probe = new WebView(this);
        probe.getSettings().setLoadsImagesAutomatically(false);
        probe.setWebViewClient(new WebViewClient() {
            private boolean done;

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return empty();
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                grab(r.getUrl().toString());
                return true;
            }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap f) {
                grab(url);
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                done = true;
                closeProbe(probe);
                return true;
            }

            private void grab(final String url) {
                if (done || url == null || url.equals("about:blank")) return;
                done = true;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        closeProbe(probe);
                        askPopup(url, opener);
                    }
                });
            }
        });
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                closeProbe(probe);
            }
        }, POPUP_WAIT_MS);
        return probe;
    }

    /** Hủy WebView ẩn (gọi nhiều lần cũng không sao). */
    private void closeProbe(WebView probe) {
        if (probe == null || popupProbe != probe) return;
        popupProbe = null;
        probe.stopLoading();
        probe.destroy();
    }

    /** Trang muốn mở tab mới: hỏi người dùng (tên miền đã chặn thì bỏ qua im lặng). */
    private void askPopup(final String url, final Tab opener) {
        Uri u = Uri.parse(url);
        final String host = u.getHost();
        String sc = u.getScheme();
        if (host == null || sc == null || !(sc.equals("http") || sc.equals("https"))) return;
        if (adBlock.isBlocked(host, adBlockOn) || isFinishing()) return;
        if (popupDlg != null && popupDlg.isShowing()) return;
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("Trang muốn mở tab mới")
                .setMessage(host)
                .setPositiveButton("Mở", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dlg, int which) {
                        openNewTab(url);
                    }
                })
                .setNegativeButton("Bỏ qua", null);
        // Popup cùng trang đang xem thì không mời chặn, tránh tự khóa trang
        if (!AdBlock.site(host).equals(AdBlock.site(Uri.parse(opener.url).getHost()))) {
            b.setNeutralButton("Chặn vĩnh viễn", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dlg, int which) {
                    confirmBlock(host, null);
                }
            });
        }
        popupDlg = b.show();
    }

    // ================================================================= chặn quảng cáo

    /** Hỏi lại trước khi chặn, vì không có nút bỏ chặn. */
    private void confirmBlock(String raw, final Runnable after) {
        final String host = AdBlock.normalize(raw);
        if (host == null) {
            toast("Tên miền không hợp lệ");
            return;
        }
        // "com.vn", "co.uk"... là đuôi chung: chặn nó là mất hàng loạt trang
        if (host.equals("google.com") || host.matches("(com|net|org|edu|gov|co)\\.[a-z]{2}")) {
            toast("Không chặn được tên miền này");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Chặn vĩnh viễn?")
                .setMessage(host + "\n\nChặn cả tên miền con và không bỏ chặn được trong app.")
                .setPositiveButton("Chặn", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dlg, int which) {
                        adBlock.addCustom(host);
                        toast("Đã chặn " + host);
                        if (after != null) after.run();
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void setPicking(boolean on) {
        picking = on;
        pickBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) playerBtn.setVisibility(View.GONE);
        else updatePlayerButton();
    }

    private void startPicking() {
        Tab t = current();
        if (t == null || t.web == null || t.held) return;
        if (!javaScript) {
            toast("Cần bật JavaScript để chọn quảng cáo");
            return;
        }
        setPicking(true);
    }

    private void pickAt(final WebView w, float fx, float fy) {
        setPicking(false);
        final Tab t = current();
        if (t == null || t.web != w) return;
        w.evaluateJavascript(PICK_JS + "(" + fx + "," + fy + ")", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String json) {
                if (current() == t && t.web == w && !isFinishing()) showPicked(t, w, json);
            }
        });
    }

    private void showPicked(Tab t, final WebView w, String json) {
        if (json == null || json.equals("null")) {
            toast("Không thấy gì để chặn ở chỗ này");
            return;
        }
        String own = AdBlock.site(Uri.parse(t.url).getHost());
        final ArrayList<String> hosts = new ArrayList<>();
        try {
            JSONArray urls = new JSONObject(json).getJSONArray("urls");
            for (int i = 0; i < urls.length(); i++) {
                String h = AdBlock.normalize(Uri.parse(urls.getString(i)).getHost());
                if (h != null && !hosts.contains(h) && !AdBlock.site(h).equals(own)) hosts.add(h);
            }
        } catch (JSONException e) {
            toast("Không đọc được phần tử này");
            return;
        }
        final Runnable hide = new Runnable() {
            @Override
            public void run() {
                if (current() != null && current().web == w) w.evaluateJavascript(HIDE_JS, null);
            }
        };
        final String[] items = new String[hosts.size() + 1];
        for (int i = 0; i < hosts.size(); i++) items[i] = "Chặn vĩnh viễn: " + hosts.get(i);
        items[hosts.size()] = "Chỉ ẩn lần này (không chặn tên miền)";
        new AlertDialog.Builder(this)
                .setTitle(hosts.isEmpty() ? "Quảng cáo của chính trang này" : "Chặn gì?")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dlg, int which) {
                        if (which < hosts.size()) confirmBlock(hosts.get(which), hide);
                        else hide.run();
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    // ================================================================= toàn màn hình (xem phim)

    private void enterFullscreen(View view, WebChromeClient.CustomViewCallback cb) {
        if (customView != null) {
            cb.onCustomViewHidden();
            return;
        }
        customView = view;
        customCb = cb;
        fullscreenHolder.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        fullscreenHolder.setVisibility(View.VISIBLE);
        fullscreenHolder.setKeepScreenOn(true);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        updatePlayerButton();
    }

    // ================================================================= trình phát video

    private void updatePlayerButton() {
        Tab t = current();
        boolean show = t != null && customView == null && !picking && t.sniffer.best() != null;
        playerBtn.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /** manual = true: mở cả video ngắn (mục menu). Link chưa biết độ dài thì đo trước. */
    private void openPlayer(final boolean manual) {
        final Tab t = current();
        if (t == null || t.web == null || measuring) return;
        if (!t.sniffer.needsMeasure()) {
            startPlayer(t, manual);
            return;
        }
        measuring = true;
        toast("Đang đo video…");
        final String page = t.url;
        t.sniffer.measure(activeUA, new Runnable() {
            @Override
            public void run() {
                measuring = false;
                if (resumed && current() == t && t.web != null && page.equals(t.url)) {
                    startPlayer(t, manual);
                }
                updatePlayerButton();
            }
        });
        // Trang chuyển đi giữa chừng thì done không được gọi: tự mở khóa
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                measuring = false;
            }
        }, 13000);
    }

    private void startPlayer(Tab t, boolean manual) {
        VideoSniffer.Source s = manual ? t.sniffer.latest() : t.sniffer.best();
        if (s == null) {
            toast("Chưa phát hiện video để phát");
            return;
        }
        long pos = s.posMs > 0 ? s.posMs : t.sniffer.hintPos();
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra(PlayerActivity.EXTRA_URL, s.url);
        i.putExtra(PlayerActivity.EXTRA_REFERER, s.referer);
        i.putExtra(PlayerActivity.EXTRA_UA, activeUA);
        i.putExtra(PlayerActivity.EXTRA_COOKIE, CookieManager.getInstance().getCookie(s.url));
        i.putExtra(PlayerActivity.EXTRA_TITLE, t.title);
        i.putExtra(PlayerActivity.EXTRA_POS, pos);
        // Máy ít RAM: bỏ tab nền trước khi mở trình phát
        if (autoDiscard) {
            for (Tab x : tabs) discardTab(x);
        }
        startActivity(i);
        releaseCurrent();
    }

    /** Hủy trang đang xem để quảng cáo phía sau không chạy; thoát trình phát thì tải lại. */
    private void releaseCurrent() {
        Tab t = current();
        if (t == null || t.web == null) return;
        final WebView old = t.web;
        Bundle state = new Bundle();
        t.state = old.saveState(state) != null ? state : null;
        webHolder.removeView(old);
        t.web = null;
        t.pending = true;
        t.sniffer.reset();
        released = true;
        setProgressUi(0);
        updatePlayerButton();
        old.stopLoading();
        old.onPause();
        ui.post(new Runnable() {
            @Override
            public void run() {
                old.destroy();
            }
        });
    }

    private void reloadReleased() {
        released = false;
        Tab t = current();
        if (t == null || t.web != null) return; // đã được tải lại (vd: mở link từ app khác)
        attachWeb(t);
        t.pending = false;
        if (t.state == null || t.web.restoreState(t.state) == null) t.web.loadUrl(t.url);
        t.state = null;
    }

    private void exitFullscreen() {
        if (customView == null) return;
        fullscreenHolder.removeView(customView);
        fullscreenHolder.setVisibility(View.GONE);
        fullscreenHolder.setKeepScreenOn(false);
        customView = null;
        if (customCb != null) customCb.onCustomViewHidden();
        customCb = null;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        updatePlayerButton();
    }

    // ================================================================= menu

    private void showMenu() {
        String[] items = {
                "Tab mới",
                "Tiến",
                "Tải lại",
                "Lịch sử",
                "Chạm vào quảng cáo để chặn",
                "Chặn quảng cáo: " + (adBlockOn ? "BẬT" : "TẮT"),
                "Chặn thêm tên miền…",
                "Chế độ nhẹ (ảnh, JavaScript)…",
                "Chế độ: " + (desktop ? "MÁY TÍNH" : "ĐIỆN THOẠI"),
                "Xóa cache và cookie",
                "Tự bỏ tab nền khi thiếu RAM: " + (autoDiscard ? "BẬT" : "TẮT"),
                "Mở trình phát video",
                "Thoát"
        };
        new AlertDialog.Builder(this)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dlg, int which) {
                        onMenu(which);
                    }
                })
                .show();
    }

    private void onMenu(int which) {
        Tab t = current();
        if (t == null || t.web == null) return;
        switch (which) {
            case 0:
                openNewTab(HOME);
                break;
            case 1:
                if (t.web.canGoForward()) t.web.goForward();
                break;
            case 2:
                if (t.held) loadInCurrent(t.url);
                else t.web.reload();
                break;
            case 3:
                showHistory();
                break;
            case 4:
                startPicking();
                break;
            case 5:
                adBlockOn = !adBlockOn;
                prefs.edit().putBoolean("adblock", adBlockOn).apply();
                toast("Chặn quảng cáo: " + (adBlockOn ? "BẬT" : "TẮT"));
                t.web.reload();
                break;
            case 6:
                showAddBlock();
                break;
            case 7:
                showLight();
                break;
            case 8:
                desktop = !desktop;
                prefs.edit().putBoolean("desktop", desktop).apply();
                for (Tab x : tabs) {
                    if (x.web == null) continue;
                    applyUA(x.web);
                    if (!x.pending) x.web.reload();
                }
                toast("Chế độ: " + (desktop ? "MÁY TÍNH" : "ĐIỆN THOẠI"));
                break;
            case 9:
                t.web.clearCache(true);
                CookieManager.getInstance().removeAllCookies(null);
                WebStorage.getInstance().deleteAllData();
                toast("Đã xóa cache và cookie");
                break;
            case 10:
                autoDiscard = !autoDiscard;
                prefs.edit().putBoolean("autodiscard", autoDiscard).apply();
                toast("Tự bỏ tab nền khi thiếu RAM: " + (autoDiscard ? "BẬT" : "TẮT"));
                break;
            case 11:
                openPlayer(true);
                break;
            case 12:
                finish();
                break;
            default:
                break;
        }
    }

    private void showLight() {
        final boolean[] on = {images, javaScript};
        new AlertDialog.Builder(this)
                .setTitle("Bỏ dấu chọn để tắt (nhẹ hơn)")
                .setMultiChoiceItems(new String[]{"Tải ảnh", "Chạy JavaScript"}, on.clone(),
                        new DialogInterface.OnMultiChoiceClickListener() {
                            @Override
                            public void onClick(DialogInterface dlg, int which, boolean checked) {
                                on[which] = checked;
                            }
                        })
                .setPositiveButton("Áp dụng", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dlg, int which) {
                        if (on[0] == images && on[1] == javaScript) return;
                        images = on[0];
                        javaScript = on[1];
                        prefs.edit().putBoolean("images", images).putBoolean("js", javaScript)
                                .apply();
                        for (Tab x : tabs) {
                            if (x.web == null) continue;
                            applyLight(x.web.getSettings());
                            if (!x.pending) x.web.reload();
                        }
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void showAddBlock() {
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setHint("vd: ads.example.com");
        new AlertDialog.Builder(this)
                .setTitle("Chặn tên miền")
                .setMessage("Nhập tên miền muốn chặn vĩnh viễn (chặn cả tên miền con).")
                .setView(et)
                .setPositiveButton("Chặn", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dlg, int which) {
                        confirmBlock(et.getText().toString(), null);
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    // ================================================================= lịch sử

    private void showHistory() {
        final ArrayList<History.Entry> items = history.snapshot();
        if (items.isEmpty()) {
            toast("Chưa có lịch sử");
            return;
        }
        final SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm", Locale.getDefault());
        ArrayAdapter<History.Entry> adapter = new ArrayAdapter<History.Entry>(
                this, android.R.layout.simple_list_item_2, android.R.id.text1, items) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View v = convertView != null ? convertView
                        : getLayoutInflater().inflate(android.R.layout.simple_list_item_2, parent, false);
                History.Entry e = items.get(position);
                TextView t1 = (TextView) v.findViewById(android.R.id.text1);
                TextView t2 = (TextView) v.findViewById(android.R.id.text2);
                t1.setText(e.title.isEmpty() ? e.url : e.title);
                t1.setSingleLine(true);
                t1.setEllipsize(TextUtils.TruncateAt.END);
                t2.setText(fmt.format(new Date(e.time)) + "  " + e.url);
                t2.setSingleLine(true);
                t2.setEllipsize(TextUtils.TruncateAt.END);
                return v;
            }
        };
        final ListView lv = new ListView(this);
        lv.setAdapter(adapter);
        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Lịch sử (ấn giữ để xóa)")
                .setView(lv)
                .setPositiveButton("Đóng", null)
                .setNegativeButton("Xóa hết", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        confirmClearHistory();
                    }
                })
                .show();
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                dlg.dismiss();
                loadInCurrent(items.get(position).url);
            }
        });
        lv.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                askDeleteHistory(items.get(position), items, adapter);
                return true;
            }
        });
    }

    private void askDeleteHistory(final History.Entry e, final ArrayList<History.Entry> items,
                                  final ArrayAdapter<History.Entry> adapter) {
        final String host = History.hostOf(e.url);
        String[] choices = {"Xóa mục này", "Xóa mọi mục của " + host};
        new AlertDialog.Builder(this)
                .setTitle(e.title.isEmpty() ? e.url : e.title)
                .setItems(choices, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) history.remove(e.url);
                        else history.removeHost(host);
                        items.clear();
                        items.addAll(history.snapshot());
                        adapter.notifyDataSetChanged();
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void confirmClearHistory() {
        new AlertDialog.Builder(this)
                .setMessage("Xóa toàn bộ lịch sử?")
                .setPositiveButton("Xóa hết", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        history.clear();
                        toast("Đã xóa lịch sử");
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }
}
