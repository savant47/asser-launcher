package com.asser.remote;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.asser.remote.net.PhoneStoreClient;
import com.asser.remote.net.TvClient;
import com.asser.remote.net.TvDevice;
import com.asser.remote.net.TvDiscovery;
import com.asser.remote.util.DiagnosticLogger;
import com.asser.remote.util.Prefs;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Ultra-light single-screen Arabic RTL Phone Remote, Touch Mouse, URL Cast & LAN APK Pusher.
 * Zero GMS, zero AndroidX, zero launcher/home intent.
 */
public final class RemoteActivity extends Activity {
    private static final int REQ_PICK_APK = 4101;

    private Prefs prefs;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<TvDevice> discovered = new ArrayList<TvDevice>();

    private ScrollView scrollRoot;
    private LinearLayout root;
    private TextView headerTv;
    private TextView statusTv;
    private TextView pairBadgeTv;
    private TextView cmdStatusTv;
    private EditText emailEt;
    private EditText ipEt;
    private EditText castEt;
    private Button btnScan;
    private Button btnConnect;
    private Button btnMouseToggle;
    private LinearLayout mousePanel;
    private TextView mousePadView;
    private TextView sensLabelTv;
    private SeekBar sensBar;
    private Button btnCast;
    private Button btnTvApps;
    private Button btnStorePush;
    private Button btnLocalApk;
    private Button btnLogs;
    private Button btnTheme;
    private final List<Button> styledButtons = new ArrayList<Button>();

    private String pendingSharedUrl = null;
    private boolean mousePanelOpen = false;
    private float lastTouchX = 0f;
    private float lastTouchY = 0f;
    private float downTouchX = 0f;
    private float downTouchY = 0f;
    private float pendingDx = 0f;
    private float pendingDy = 0f;
    private boolean touchMoved = false;
    private boolean longPressFired = false;
    private long lastMoveSendMs = 0L;
    private Runnable longPressRunnable;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = Prefs.get(this);
        buildUi();
        applyTheme();
        updatePairBadge();
        handleShareIntent(getIntent());
        DiagnosticLogger.log("UI", "RemoteActivity started v" + BuildConfig.VERSION_NAME);

        if (!prefs.getLastIp().isEmpty() && !prefs.getToken().isEmpty()) {
            connectManualIp(prefs.getLastIp(), true);
        }
    }

    @Override
    protected void onPause() {
        saveCredentialsSilent();
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShareIntent(intent);
    }

    private void handleShareIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        if (Intent.ACTION_SEND.equals(intent.getAction()) && "text/plain".equals(intent.getType())) {
            String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (shared != null && !shared.trim().isEmpty()) {
                String extracted = extractFirstUrl(shared.trim());
                castEt.setText(extracted);
                pendingSharedUrl = extracted;
                DiagnosticLogger.log("SHARE", "Received URL: " + extracted);
                String ip = ipEt.getText().toString().trim();
                if (!ip.isEmpty() && !prefs.getToken().isEmpty()) {
                    sendCast(extracted);
                    pendingSharedUrl = null;
                } else {
                    Toast.makeText(this, "تم استلام الرابط. اضبط البريد وIP الشاشة ثم اضغط بث.", Toast.LENGTH_LONG).show();
                }
            }
        }
    }

    private void buildUi() {
        float d = getResources().getDisplayMetrics().density;
        int p = Math.round(14f * d);
        int gap = Math.round(8f * d);

        scrollRoot = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(p, p, p, p);
        scrollRoot.addView(root);

        // Header
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        headerTv = new TextView(this);
        headerTv.setText("Asser Remote — v" + BuildConfig.VERSION_NAME);
        headerTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
        headerTv.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(headerTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnTheme = makeBtn("☀️ / 🌙", false);
        btnTheme.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.setDarkTheme(!prefs.isDarkTheme());
                applyTheme();
            }
        });
        top.addView(btnTheme);
        root.addView(top);

        statusTv = new TextView(this);
        statusTv.setText("غير متصل — أدخل نفس البريد في التلفاز واضغط بحث");
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        statusTv.setPadding(0, gap / 2, 0, 2);
        root.addView(statusTv);

        pairBadgeTv = new TextView(this);
        pairBadgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        pairBadgeTv.setPadding(0, 0, 0, gap / 2);
        root.addView(pairBadgeTv);

        cmdStatusTv = new TextView(this);
        cmdStatusTv.setText("الأمر الأخير: جاهز");
        cmdStatusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        cmdStatusTv.setPadding(gap, gap / 2, gap, gap / 2);
        root.addView(cmdStatusTv);

        // 1. Account & Wi-Fi/Hotspot Link Bar
        emailEt = new EditText(this);
        emailEt.setHint("بريد الربط (نفس البريد على الشاشة)");
        emailEt.setInputType(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        emailEt.setSingleLine(true);
        emailEt.setText(prefs.getEmail());
        root.addView(emailEt);

        LinearLayout ipRow = new LinearLayout(this);
        ipRow.setOrientation(LinearLayout.HORIZONTAL);
        ipRow.setGravity(Gravity.CENTER_VERTICAL);

        ipEt = new EditText(this);
        ipEt.setHint("IP الشاشة (مثال: 192.168.43.10)");
        ipEt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        ipEt.setSingleLine(true);
        ipEt.setText(prefs.getLastIp());
        ipRow.addView(ipEt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnConnect = makeBtn("اتصال", true);
        btnConnect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveCredentialsSilent();
                String ip = ipEt.getText().toString().trim();
                if (ip.isEmpty()) {
                    reportCmdError("اتصال", "أدخل IP الشاشة أولاً.");
                    return;
                }
                connectManualIp(ip, false);
            }
        });
        ipRow.addView(btnConnect);

        btnScan = makeBtn("بحث تلقائي", true);
        btnScan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveCredentialsSilent();
                startDiscovery();
            }
        });
        ipRow.addView(btnScan);
        root.addView(ipRow);

        // 2. D-Pad & Media Remote (explicitly forced LTR so physical ◀ is always left and ▶ is always right)
        addSectionSpace(gap);
        LinearLayout dpadContainer = new LinearLayout(this);
        dpadContainer.setOrientation(LinearLayout.VERTICAL);
        dpadContainer.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);

        LinearLayout dpadUpRow = row();
        dpadUpRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        dpadUpRow.setGravity(Gravity.CENTER);
        dpadUpRow.addView(makeKeyBtn("▲", "up", false), dpLp(96, 52, gap / 2));
        dpadContainer.addView(dpadUpRow);

        LinearLayout dpadMidRow = row();
        dpadMidRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        dpadMidRow.setGravity(Gravity.CENTER);
        dpadMidRow.addView(makeKeyBtn("◀", "left", false), dpLp(86, 52, gap / 2));
        dpadMidRow.addView(makeKeyBtn("OK", "ok", true), dpLp(86, 52, gap / 2));
        dpadMidRow.addView(makeKeyBtn("▶", "right", false), dpLp(86, 52, gap / 2));
        dpadContainer.addView(dpadMidRow);

        LinearLayout dpadDownRow = row();
        dpadDownRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        dpadDownRow.setGravity(Gravity.CENTER);
        dpadDownRow.addView(makeKeyBtn("▼", "down", false), dpLp(96, 52, gap / 2));
        dpadContainer.addView(dpadDownRow);

        root.addView(dpadContainer);

        LinearLayout navRow = row();
        navRow.addView(makeKeyBtn("رجوع", "back", false), wLp(1f, gap / 2));
        navRow.addView(makeKeyBtn("الرئيسية", "home", false), wLp(1f, gap / 2));
        navRow.addView(makeKeyBtn("القائمة", "menu", false), wLp(1f, gap / 2));
        root.addView(navRow);

        LinearLayout volRow = row();
        volRow.addView(makeKeyBtn("🔊 +", "volume_up", false), wLp(1f, gap / 2));
        volRow.addView(makeKeyBtn("🔉 -", "volume_down", false), wLp(1f, gap / 2));
        volRow.addView(makeKeyBtn("🔇 كتم", "mute", false), wLp(1f, gap / 2));
        root.addView(volRow);

        LinearLayout quickRow = row();
        Button btnSource = makeBtn("سورس / TV", true);
        btnSource.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runLaunchSource();
            }
        });
        quickRow.addView(btnSource, wLp(1f, gap / 2));

        Button btnClock = makeBtn("الساعة العائمة", false);
        btnClock.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runClockToggle();
            }
        });
        quickRow.addView(btnClock, wLp(1f, gap / 2));

        Button btnClean = makeBtn("تنظيف الرام", false);
        btnClean.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runCleanRam();
            }
        });
        quickRow.addView(btnClean, wLp(1f, gap / 2));
        root.addView(quickRow);

        // 2b. Toggleable Touch Mouse Trackpad
        addSectionSpace(gap / 2);
        btnMouseToggle = makeBtn("🖱️ ماوس اللمس: إظهار المؤشر واللوحة", false);
        btnMouseToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleTouchMouse();
            }
        });
        root.addView(btnMouseToggle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mousePanel = new LinearLayout(this);
        mousePanel.setOrientation(LinearLayout.VERTICAL);
        mousePanel.setVisibility(View.GONE);
        mousePanel.setPadding(0, gap / 2, 0, gap / 2);

        sensLabelTv = new TextView(this);
        sensLabelTv.setText("حساسية المؤشر: " + prefs.getMouseSensitivity());
        sensLabelTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        mousePanel.addView(sensLabelTv);

        sensBar = new SeekBar(this);
        sensBar.setMax(35);
        sensBar.setProgress(Math.max(0, prefs.getMouseSensitivity() - 5));
        sensBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int s = progress + 5;
                prefs.setMouseSensitivity(s);
                sensLabelTv.setText("حساسية المؤشر: " + s);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        mousePanel.addView(sensBar);

        LinearLayout padAndScroll = row();
        mousePadView = new TextView(this);
        mousePadView.setText("اسحب لتحريك المؤشر\nاضغط للنقر • مطوّل للقائمة");
        mousePadView.setGravity(Gravity.CENTER);
        mousePadView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        GradientDrawable padBg = new GradientDrawable();
        padBg.setCornerRadius(12f * d);
        padBg.setColor(Color.parseColor("#161B22"));
        padBg.setStroke(Math.round(2f * d), Color.parseColor("#38BDF8"));
        mousePadView.setBackground(padBg);
        setupTrackpadTouch(mousePadView);

        LinearLayout.LayoutParams padLp = new LinearLayout.LayoutParams(0, Math.round(165f * d), 1f);
        padLp.setMargins(0, gap / 2, gap / 2, 0);
        padAndScroll.addView(mousePadView, padLp);

        LinearLayout scrollCol = new LinearLayout(this);
        scrollCol.setOrientation(LinearLayout.VERTICAL);
        Button btnScrollUp = makeBtn("▲\nتمرير", false);
        btnScrollUp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendPointerAction("scroll", 0f, -180f, true);
            }
        });
        Button btnScrollDown = makeBtn("▼\nتمرير", false);
        btnScrollDown.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendPointerAction("scroll", 0f, 180f, true);
            }
        });
        scrollCol.addView(btnScrollUp, new LinearLayout.LayoutParams(Math.round(74f * d), 0, 1f));
        scrollCol.addView(btnScrollDown, new LinearLayout.LayoutParams(Math.round(74f * d), 0, 1f));
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Math.round(165f * d));
        scLp.topMargin = gap / 2;
        padAndScroll.addView(scrollCol, scLp);

        mousePanel.addView(padAndScroll);
        root.addView(mousePanel);

        // 3. Quick Cast Bar
        addSectionSpace(gap);
        castEt = new EditText(this);
        castEt.setHint("رابط فيديو مباشر (.mp4 / .m3u8) أو صفحة ويب");
        castEt.setSingleLine(true);
        root.addView(castEt);

        btnCast = makeBtn("بث على الشاشة 📺", true);
        btnCast.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String url = castEt.getText().toString().trim();
                if (url.isEmpty()) {
                    reportCmdError("بث", "أدخل رابط البث أولاً.");
                    return;
                }
                sendCast(url);
            }
        });
        root.addView(btnCast, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 4. TV Apps & Store Push
        addSectionSpace(gap);
        LinearLayout toolsRow = row();
        btnTvApps = makeBtn("تطبيقات الشاشة", false);
        btnTvApps.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openTvAppsDialog();
            }
        });
        toolsRow.addView(btnTvApps, wLp(1f, gap / 2));

        btnStorePush = makeBtn("دفع من المتجر", false);
        btnStorePush.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openStorePushDialog();
            }
        });
        toolsRow.addView(btnStorePush, wLp(1f, gap / 2));
        root.addView(toolsRow);

        LinearLayout toolsRow2 = row();
        btnLocalApk = makeBtn("إرسال APK من الهاتف", false);
        btnLocalApk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickLocalApk();
            }
        });
        toolsRow2.addView(btnLocalApk, wLp(1f, gap / 2));

        btnLogs = makeBtn("سجل التشخيص", false);
        btnLogs.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLogsDialog();
            }
        });
        toolsRow2.addView(btnLogs, wLp(1f, gap / 2));
        root.addView(toolsRow2);

        setContentView(scrollRoot);
    }

    private void setupTrackpadTouch(View pad) {
        pad.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    downTouchX = ev.getX();
                    downTouchY = ev.getY();
                    lastTouchX = downTouchX;
                    lastTouchY = downTouchY;
                    pendingDx = 0f;
                    pendingDy = 0f;
                    touchMoved = false;
                    longPressFired = false;
                    longPressRunnable = new Runnable() {
                        @Override
                        public void run() {
                            if (!touchMoved) {
                                longPressFired = true;
                                sendPointerAction("long_press", 0f, 0f, true);
                            }
                        }
                    };
                    mainHandler.postDelayed(longPressRunnable, 550L);
                    return true;
                }
                if (action == MotionEvent.ACTION_MOVE) {
                    float dx = ev.getX() - lastTouchX;
                    float dy = ev.getY() - lastTouchY;
                    lastTouchX = ev.getX();
                    lastTouchY = ev.getY();
                    float totalMove = Math.abs(ev.getX() - downTouchX) + Math.abs(ev.getY() - downTouchY);
                    if (totalMove > 10f && !touchMoved) {
                        touchMoved = true;
                        if (longPressRunnable != null) {
                            mainHandler.removeCallbacks(longPressRunnable);
                        }
                    }
                    if (touchMoved) {
                        float scale = prefs.getMouseSensitivity() / 10f;
                        pendingDx += dx * scale;
                        pendingDy += dy * scale;
                        long now = System.currentTimeMillis();
                        if (now - lastMoveSendMs >= 45L && (Math.abs(pendingDx) >= 1f || Math.abs(pendingDy) >= 1f)) {
                            lastMoveSendMs = now;
                            float sendX = pendingDx;
                            float sendY = pendingDy;
                            pendingDx = 0f;
                            pendingDy = 0f;
                            sendPointerAction("move", sendX, sendY, false);
                        }
                    }
                    return true;
                }
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    if (longPressRunnable != null) {
                        mainHandler.removeCallbacks(longPressRunnable);
                    }
                    if (action == MotionEvent.ACTION_UP && !touchMoved && !longPressFired) {
                        sendPointerAction("tap", 0f, 0f, true);
                    } else if (touchMoved && (Math.abs(pendingDx) >= 1f || Math.abs(pendingDy) >= 1f)) {
                        sendPointerAction("move", pendingDx, pendingDy, false);
                        pendingDx = 0f;
                        pendingDy = 0f;
                    }
                    return true;
                }
                return false;
            }
        });
    }

    private void toggleTouchMouse() {
        mousePanelOpen = !mousePanelOpen;
        mousePanel.setVisibility(mousePanelOpen ? View.VISIBLE : View.GONE);
        btnMouseToggle.setText(mousePanelOpen ? "🖱️ ماوس اللمس: إخفاء المؤشر واللوحة" : "🖱️ ماوس اللمس: إظهار المؤشر واللوحة");
        sendPointerAction(mousePanelOpen ? "show" : "hide", 0f, 0f, true);
    }

    private void sendPointerAction(final String action, final float dx, final float dy, final boolean showErrorsToast) {
        final String ip = requireIpAndToken();
        if (ip == null) {
            return;
        }
        final String token = prefs.getToken();
        final long t0 = System.currentTimeMillis();
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONObject resp = TvClient.sendPointer(ip, token, action, dx, dy);
                    final long ms = System.currentTimeMillis() - t0;
                    final boolean ok = resp.optBoolean("dispatched", resp.optBoolean("ok", false));
                    final String method = resp.optString("method", "?");
                    final String err = resp.optString("error", "");
                    if (!"move".equals(action) || !ok) {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (ok) {
                                    cmdStatusTv.setText("✓ مؤشر (" + action + ") via " + method + " [" + ms + "ms]");
                                    cmdStatusTv.setTextColor(Color.parseColor("#22C55E"));
                                } else {
                                    cmdStatusTv.setText("✗ مؤشر (" + action + "): " + err);
                                    cmdStatusTv.setTextColor(Color.parseColor("#F87171"));
                                    if (showErrorsToast) {
                                        Toast.makeText(RemoteActivity.this, err, Toast.LENGTH_LONG).show();
                                    }
                                }
                            }
                        });
                    }
                } catch (final Exception e) {
                    DiagnosticLogger.log("POINTER", action + " err: " + e.getMessage());
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            cmdStatusTv.setText("✗ مؤشر (" + action + "): " + e.getMessage());
                            cmdStatusTv.setTextColor(Color.parseColor("#F87171"));
                            if (showErrorsToast) {
                                Toast.makeText(RemoteActivity.this, e.getMessage(), Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                }
            }
        });
    }

    private void applyTheme() {
        boolean dark = prefs.isDarkTheme();
        int bg = Color.parseColor(dark ? "#0D1117" : "#F1F5F9");
        int fg = Color.parseColor(dark ? "#E6EDF3" : "#0F172A");
        int sub = Color.parseColor(dark ? "#8B949E" : "#475569");
        int hint = Color.parseColor(dark ? "#6E7681" : "#64748B");

        scrollRoot.setBackgroundColor(bg);
        root.setBackgroundColor(bg);
        headerTv.setTextColor(fg);
        statusTv.setTextColor(sub);
        pairBadgeTv.setTextColor(sub);
        cmdStatusTv.setTextColor(sub);
        cmdStatusTv.setBackgroundColor(Color.parseColor(dark ? "#161B22" : "#E2E8F0"));
        sensLabelTv.setTextColor(sub);
        mousePadView.setTextColor(sub);

        EditText[] ets = {emailEt, ipEt, castEt};
        for (EditText et : ets) {
            et.setTextColor(fg);
            et.setHintTextColor(hint);
        }

        for (Button b : styledButtons) {
            boolean primary = Boolean.TRUE.equals(b.getTag());
            if (primary) {
                b.setBackgroundResource(R.drawable.remote_btn_primary);
                b.setTextColor(Color.WHITE);
            } else {
                b.setBackgroundResource(dark ? R.drawable.remote_btn_dark : R.drawable.remote_btn_light);
                b.setTextColor(fg);
            }
        }
    }

    private Button makeBtn(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTag(Boolean.valueOf(primary));
        styledButtons.add(b);
        return b;
    }

    private Button makeKeyBtn(String text, final String key, boolean primary) {
        Button b = makeBtn(text, primary);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendKey(key);
            }
        });
        return b;
    }

    private LinearLayout row() {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.HORIZONTAL);
        return ll;
    }

    private void addSectionSpace(int dpPx) {
        View v = new View(this);
        root.addView(v, new LinearLayout.LayoutParams(1, dpPx));
    }

    private LinearLayout.LayoutParams wLp(float weight, int m) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.setMargins(m, m, m, m);
        return lp;
    }

    private LinearLayout.LayoutParams dpLp(int wDp, int hDp, int m) {
        float d = getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.round(wDp * d), Math.round(hDp * d));
        lp.setMargins(m, m, m, m);
        return lp;
    }

    private void saveCredentialsSilent() {
        String email = emailEt.getText().toString().trim();
        prefs.setEmail(email);
        String ip = ipEt.getText().toString().trim();
        if (!ip.isEmpty()) {
            prefs.setLastTv(ip, prefs.getLastName());
        }
        updatePairBadge();
    }

    private void updatePairBadge() {
        pairBadgeTv.setText("بصمة مفتاح الربط (SHA-256): #" + prefs.getTokenPrefix() + "  (يجب أن تطابق التلفاز)");
    }

    private String requireIpAndToken() {
        saveCredentialsSilent();
        String ip = ipEt.getText().toString().trim();
        if (prefs.getToken().isEmpty()) {
            reportCmdError("تحقق", "أدخل بريد الربط أولاً (نفس البريد على التلفاز).");
            return null;
        }
        if (ip.isEmpty()) {
            reportCmdError("تحقق", "اضغط بحث تلقائي أو أدخل IP الشاشة.");
            return null;
        }
        return ip;
    }

    private void reportCmdOk(String cmd, String detail) {
        cmdStatusTv.setText("✓ " + cmd + ": " + detail);
        cmdStatusTv.setTextColor(Color.parseColor("#22C55E"));
    }

    private void reportCmdError(String cmd, String msg) {
        cmdStatusTv.setText("✗ " + cmd + ": " + msg);
        cmdStatusTv.setTextColor(Color.parseColor("#F87171"));
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private void startDiscovery() {
        final String token = prefs.getToken();
        if (token.isEmpty()) {
            reportCmdError("بحث", "أدخل بريد الربط أولاً.");
            return;
        }
        statusTv.setText("جاري البحث عبر Wi-Fi / Hotspot...");
        btnScan.setEnabled(false);
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final List<TvDevice> list = TvDiscovery.discover(token, prefs.getLastIp());
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        btnScan.setEnabled(true);
                        discovered.clear();
                        discovered.addAll(list);
                        if (list.isEmpty()) {
                            statusTv.setText("لم يتم العثور على شاشة. تأكد من نفس الشبكة والبريد (#" + prefs.getTokenPrefix() + ") أو أدخل IP يدوياً.");
                            reportCmdError("بحث", "لا توجد شاشة مطابقة لبصمة #" + prefs.getTokenPrefix());
                            return;
                        }
                        if (list.size() == 1) {
                            selectDevice(list.get(0));
                        } else {
                            String[] names = new String[list.size()];
                            for (int i = 0; i < list.size(); i++) {
                                names[i] = list.get(i).toString();
                            }
                            new AlertDialog.Builder(RemoteActivity.this)
                                    .setTitle("اختر الشاشة")
                                    .setItems(names, new DialogInterface.OnClickListener() {
                                        @Override
                                        public void onClick(DialogInterface dialog, int which) {
                                            selectDevice(list.get(which));
                                        }
                                    })
                                    .show();
                        }
                    }
                });
            }
        });
    }

    private void selectDevice(TvDevice d) {
        ipEt.setText(d.ip);
        prefs.setLastTv(d.ip, d.deviceName);
        statusTv.setText("● متصل: " + d.deviceName + " (" + d.ip + ") | RAM: " + d.freeRamMb + " MB | v" + d.version);
        reportCmdOk("ربط", "متصل بـ " + d.ip);
        DiagnosticLogger.log("LINK", "Connected " + d.deviceName + " @ " + d.ip);
        if (pendingSharedUrl != null) {
            String u = pendingSharedUrl;
            pendingSharedUrl = null;
            sendCast(u);
        }
    }

    private void connectManualIp(final String ip, final boolean silent) {
        final String token = prefs.getToken();
        if (token.isEmpty()) {
            if (!silent) {
                reportCmdError("اتصال", "أدخل بريد الربط أولاً.");
            }
            return;
        }
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final TvDevice d = TvClient.ping(ip, token, 1800);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            selectDevice(d);
                        }
                    });
                } catch (final Exception e) {
                    DiagnosticLogger.log("LINK", "Ping failed " + ip + ": " + e.getMessage());
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            statusTv.setText("تعذر الاتصال بـ " + ip + " (" + e.getMessage() + ")");
                            if (!silent) {
                                reportCmdError("اتصال", e.getMessage());
                            }
                        }
                    });
                }
            }
        });
    }

    private void sendKey(final String key) {
        final String ip = requireIpAndToken();
        if (ip == null) {
            return;
        }
        final String token = prefs.getToken();
        final long t0 = System.currentTimeMillis();
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONObject resp = TvClient.sendDpad(ip, token, key);
                    final long ms = System.currentTimeMillis() - t0;
                    final boolean ok = resp.optBoolean("dispatched", resp.optBoolean("ok", false));
                    final String method = resp.optString("method", "?");
                    final String err = resp.optString("error", "");
                    final boolean a11y = resp.optBoolean("a11yActive", false);
                    DiagnosticLogger.log("DPAD", key + " ok=" + ok + " method=" + method + " a11y=" + a11y + " " + ms + "ms " + err);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (ok) {
                                reportCmdOk(key, method + " [" + ms + "ms]" + (a11y ? " (A11Y✓)" : ""));
                            } else {
                                reportCmdError(key, err.isEmpty() ? "لم يُنفذ الأمر" : err);
                            }
                        }
                    });
                } catch (final Exception e) {
                    DiagnosticLogger.log("DPAD", "Failed " + key + ": " + e.getMessage());
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            reportCmdError(key, e.getMessage());
                        }
                    });
                }
            }
        });
    }

    private void runLaunchSource() {
        final String ip = requireIpAndToken();
        if (ip == null) {
            return;
        }
        final String token = prefs.getToken();
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONObject obj = TvClient.launchSource(ip, token);
                    final boolean ok = obj.optBoolean("ok", obj.optBoolean("launched", false));
                    final String target = obj.optString("target", "");
                    final String detail = obj.optString("detail", "");
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (ok) {
                                String msg = !target.isEmpty() ? ("تم فتح السورس: " + target) : "تم فتح واجهة السورس/TV";
                                reportCmdOk("سورس/TV", msg);
                                Toast.makeText(RemoteActivity.this, msg, Toast.LENGTH_SHORT).show();
                            } else {
                                reportCmdError("سورس/TV", !detail.isEmpty() ? detail : "تعذر العثور على تطبيق التلفاز الأصلي");
                            }
                        }
                    });
                } catch (final Exception e) {
                    DiagnosticLogger.log("SOURCE", "launch-source err: " + e.getMessage());
                    showErr("سورس/TV", "فشل فتح السورس: " + e.getMessage());
                }
            }
        });
    }

    private void runClockToggle() {
        final String ip = requireIpAndToken();
        if (ip == null) {
            return;
        }
        final String token = prefs.getToken();
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONObject obj = TvClient.toggleClock(ip, token);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            boolean on = obj.optBoolean("clockEnabled", false);
                            String msg = on ? "تم تفعيل الساعة العائمة." : "تم إيقاف الساعة العائمة.";
                            reportCmdOk("الساعة", msg);
                            Toast.makeText(RemoteActivity.this, msg, Toast.LENGTH_SHORT).show();
                        }
                    });
                } catch (final Exception e) {
                    showErr("الساعة", "فشل تبديل الساعة: " + e.getMessage());
                }
            }
        });
    }

    private void runCleanRam() {
        final String ip = requireIpAndToken();
        if (ip == null) {
            return;
        }
        final String token = prefs.getToken();
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final JSONObject obj = TvClient.cleanRam(ip, token);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            long freeAfter = obj.optLong("freeAfterMb", 0L);
                            long freed = obj.optLong("freedMb", 0L);
                            int killed = obj.optInt("killedCount", 0);
                            statusTv.setText("● RAM المتاح بعد التنظيف: " + freeAfter + " MB (+" + freed + " MB)");
                            reportCmdOk("تنظيف", "أُغلق " + killed + " عملية | +" + freed + " MB");
                            Toast.makeText(RemoteActivity.this, "تم إغلاق " + killed + " عملية | المتاح " + freeAfter + " MB", Toast.LENGTH_SHORT).show();
                        }
                    });
                } catch (final Exception e) {
                    showErr("تنظيف", "فشل تنظيف الرام: " + e.getMessage());
                }
            }
        });
    }

    private void sendCast(final String url) {
        final String ip = requireIpAndToken();
        if (ip == null) {
            return;
        }
        final String token = prefs.getToken();
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    TvClient.castUrl(ip, token, url, "Phone Cast", "auto");
                    DiagnosticLogger.log("CAST", "Sent " + url);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            reportCmdOk("بث", "تم إرسال الرابط إلى الشاشة");
                            Toast.makeText(RemoteActivity.this, "تم إرسال البث إلى الشاشة!", Toast.LENGTH_SHORT).show();
                        }
                    });
                } catch (final Exception e) {
                    DiagnosticLogger.log("CAST", "Failed: " + e.getMessage());
                    showErr("بث", "فشل البث: " + e.getMessage());
                }
            }
        });
    }

    private void openTvAppsDialog() {
        final String ip = requireIpAndToken();
        if (ip == null) {
            return;
        }
        final String token = prefs.getToken();
        final ProgressDialog pd = ProgressDialog.show(this, "تطبيقات الشاشة", "جاري جلب التطبيقات...", true, true);
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<TvClient.TvAppEntry> apps = TvClient.getApps(ip, token);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            if (apps.isEmpty()) {
                                Toast.makeText(RemoteActivity.this, "لا توجد تطبيقات.", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            String[] labels = new String[apps.size()];
                            for (int i = 0; i < apps.size(); i++) {
                                labels[i] = apps.get(i).label;
                            }
                            new AlertDialog.Builder(RemoteActivity.this)
                                    .setTitle("تشغيل تطبيق على الشاشة")
                                    .setItems(labels, new DialogInterface.OnClickListener() {
                                        @Override
                                        public void onClick(DialogInterface dialog, int which) {
                                            final TvClient.TvAppEntry chosen = apps.get(which);
                                            executor.execute(new Runnable() {
                                                @Override
                                                public void run() {
                                                    try {
                                                        TvClient.launchApp(ip, token, chosen.packageName);
                                                        mainHandler.post(new Runnable() {
                                                            @Override
                                                            public void run() {
                                                                reportCmdOk("تشغيل", chosen.label);
                                                            }
                                                        });
                                                    } catch (Exception e) {
                                                        showErr("تشغيل", e.getMessage());
                                                    }
                                                }
                                            });
                                        }
                                    })
                                    .setNegativeButton("إغلاق", null)
                                    .show();
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            reportCmdError("تطبيقات", e.getMessage());
                        }
                    });
                }
            }
        });
    }

    private void openStorePushDialog() {
        final String ip = requireIpAndToken();
        if (ip == null) {
            return;
        }
        final String token = prefs.getToken();
        final ProgressDialog pd = ProgressDialog.show(this, "متجر التطبيقات", "جاري تحميل قائمة GitHub...", true, true);
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<PhoneStoreClient.StoreEntry> entries = PhoneStoreClient.fetchCatalog();
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            String[] items = new String[entries.size()];
                            for (int i = 0; i < entries.size(); i++) {
                                PhoneStoreClient.StoreEntry e = entries.get(i);
                                items[i] = (e.essential ? "★ " : "") + e.name + " [" + e.version + "]";
                            }
                            new AlertDialog.Builder(RemoteActivity.this)
                                    .setTitle("دفع تطبيق إلى الشاشة (Wi-Fi/Hotspot)")
                                    .setItems(items, new DialogInterface.OnClickListener() {
                                        @Override
                                        public void onClick(DialogInterface dialog, int which) {
                                            downloadAndPush(ip, token, entries.get(which));
                                        }
                                    })
                                    .setNegativeButton("إغلاق", null)
                                    .show();
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            reportCmdError("متجر", e.getMessage());
                        }
                    });
                }
            }
        });
    }

    private void downloadAndPush(final String ip, final String token, final PhoneStoreClient.StoreEntry entry) {
        final ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle("تحضير " + entry.name);
        pd.setMessage("جاري التحميل على الهاتف...");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.show();

        executor.execute(new Runnable() {
            @Override
            public void run() {
                File apk = null;
                FileInputStream fis = null;
                try {
                    apk = PhoneStoreClient.downloadToCache(RemoteActivity.this, entry, new TvClient.PushProgress() {
                        @Override
                        public void onProgress(final int percent, final long sentKb, final long totalKb) {
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    pd.setIndeterminate(percent < 0);
                                    if (percent >= 0) pd.setProgress(percent);
                                    pd.setMessage("تحميل: " + sentKb + " / " + totalKb + " KB");
                                }
                            });
                        }
                    });
                    final File finalApk = apk;
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.setTitle("جاري الإرسال للشاشة...");
                            pd.setProgress(0);
                        }
                    });
                    fis = new FileInputStream(finalApk);
                    TvClient.pushApkStream(ip, token, fis, finalApk.length(), finalApk.getName(), new TvClient.PushProgress() {
                        @Override
                        public void onProgress(final int percent, final long sentKb, final long totalKb) {
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    pd.setIndeterminate(percent < 0);
                                    if (percent >= 0) pd.setProgress(percent);
                                    pd.setMessage("رفع للشاشة: " + sentKb + " / " + totalKb + " KB");
                                }
                            });
                        }
                    });
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            reportCmdOk("APK", "تم إرسال " + entry.name + " للتثبيت");
                            Toast.makeText(RemoteActivity.this, "تم الإرسال! وافق على التثبيت في شاشة التلفاز.", Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (final Exception e) {
                    DiagnosticLogger.log("PUSH", "Store push err: " + e.getMessage());
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            reportCmdError("APK", e.getMessage());
                        }
                    });
                } finally {
                    if (fis != null) {
                        try {
                            fis.close();
                        } catch (Exception ignored) {
                        }
                    }
                    if (apk != null && apk.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        apk.delete();
                    }
                }
            }
        });
    }

    private void pickLocalApk() {
        if (requireIpAndToken() == null) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/vnd.android.package-archive", "application/octet-stream"});
        try {
            startActivityForResult(intent, REQ_PICK_APK);
        } catch (Exception e) {
            try {
                Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                fallback.addCategory(Intent.CATEGORY_OPENABLE);
                fallback.setType("*/*");
                startActivityForResult(fallback, REQ_PICK_APK);
            } catch (Exception ex) {
                reportCmdError("APK", "تعذر فتح منتقي الملفات.");
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_APK && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            final String ip = requireIpAndToken();
            if (ip == null) {
                return;
            }
            pushLocalUri(ip, prefs.getToken(), uri);
        }
    }

    private void pushLocalUri(final String ip, final String token, final Uri uri) {
        String name = "local_push.apk";
        long size = -1L;
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null);
            if (c != null && c.moveToFirst()) {
                int nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sIdx = c.getColumnIndex(OpenableColumns.SIZE);
                if (nIdx >= 0 && c.getString(nIdx) != null) name = c.getString(nIdx);
                if (sIdx >= 0 && !c.isNull(sIdx)) size = c.getLong(sIdx);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        final String finalName = name;
        final long reportedSize = size;
        final ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle("إرسال " + finalName);
        pd.setMessage("جاري قراءة الملف...");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.show();

        executor.execute(new Runnable() {
            @Override
            public void run() {
                InputStream is = null;
                File tempCopy = null;
                try {
                    long actualSize = reportedSize;
                    if (actualSize <= 0) {
                        // Buffer to temp file so Content-Length is exact
                        tempCopy = new File(getCacheDir(), "tmp_push.apk");
                        InputStream raw = getContentResolver().openInputStream(uri);
                        if (raw == null) {
                            throw new Exception("تعذر قراءة الملف.");
                        }
                        FileOutputStream fos = new FileOutputStream(tempCopy);
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = raw.read(buf)) != -1) {
                            fos.write(buf, 0, n);
                        }
                        fos.flush();
                        fos.close();
                        raw.close();
                        actualSize = tempCopy.length();
                        is = new FileInputStream(tempCopy);
                    } else {
                        is = getContentResolver().openInputStream(uri);
                    }
                    if (is == null || actualSize <= 0) {
                        throw new Exception("الملف فارغ أو غير قابل للقراءة.");
                    }
                    TvClient.pushApkStream(ip, token, is, actualSize, finalName, new TvClient.PushProgress() {
                        @Override
                        public void onProgress(final int percent, final long sentKb, final long totalKb) {
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (percent >= 0) pd.setProgress(percent);
                                    pd.setMessage(sentKb + " / " + totalKb + " KB");
                                }
                            });
                        }
                    });
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            reportCmdOk("APK", "تم إرسال " + finalName);
                            Toast.makeText(RemoteActivity.this, "تم إرسال الملف! وافق على التثبيت على الشاشة.", Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (final Exception e) {
                    DiagnosticLogger.log("PUSH", "Local APK err: " + e.getMessage());
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            pd.dismiss();
                            reportCmdError("APK", e.getMessage());
                        }
                    });
                } finally {
                    if (is != null) {
                        try {
                            is.close();
                        } catch (Exception ignored) {
                        }
                    }
                    if (tempCopy != null && tempCopy.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        tempCopy.delete();
                    }
                }
            }
        });
    }

    private void showLogsDialog() {
        final String logs = DiagnosticLogger.dump();
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(logs.isEmpty() ? "(السجل فارغ)" : logs);
        tv.setTextSize(11f);
        tv.setPadding(24, 18, 24, 18);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle("سجل التشخيص (" + DiagnosticLogger.count() + ")")
                .setView(sv)
                .setPositiveButton("نسخ", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("Asser Remote Log", logs));
                        }
                        Toast.makeText(RemoteActivity.this, "تم نسخ السجل.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton("مسح", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        DiagnosticLogger.clear();
                    }
                })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    private void showErr(final String cmd, final String msg) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                reportCmdError(cmd, msg);
            }
        });
    }

    private static String extractFirstUrl(String text) {
        String[] parts = text.split("\\s+");
        for (String p : parts) {
            if (p.startsWith("http://") || p.startsWith("https://")) {
                return p;
            }
        }
        return text;
    }

    @Override
    protected void onDestroy() {
        if (longPressRunnable != null) {
            mainHandler.removeCallbacks(longPressRunnable);
        }
        executor.shutdownNow();
        super.onDestroy();
    }
}
