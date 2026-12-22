package com.orbit.menu;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.StatFs;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Floating Orbit Mod Menu control panel.
 *
 * Tabs: Home, Memory (root /proc/<pid>/mem read-write-scan-patch),
 * Hook (Pine/ShadowHook/HiddenApiBypass status + in-app Pine test +
 * LSPosed/LibXposed command sender), Process selection, Monitor, Settings,
 * Log and About.
 */
public class OverlayService extends Service {
    private static final String[] TAB_KEYS = {
            "Home", "Memory", "Hook", "Process", "Monitor", "Settings", "Log", "About"
    };
    private static final String[] TAB_LABELS = {
            "الرئيسية", "الذاكرة", "الهوك", "العمليات", "المراقبة", "الإعدادات", "السجل", "حول"
    };
    private static final String ACTION_XPOSED_CONFIG = "com.orbit.menu.XPOSED_CONFIG";
    private static final String ACTION_XPOSED_RESULT = "com.orbit.menu.XPOSED_RESULT";

    private WindowManager wm;
    private Prefs prefs;
    private LogStore log;
    private OrbitButtonView button;
    private WindowManager.LayoutParams buttonParams;
    private LinearLayout panel;
    private WindowManager.LayoutParams panelParams;
    private LinearLayout content;
    private ScrollView contentScroll;
    private TextView fpsView;
    private String tab = "Home";
    private String query = "";
    private boolean panelOpen;
    private boolean destroyed;

    // Display frame counter
    private long frames;
    private long fpsWindowStart;
    private double fps;
    private boolean fpsRunning;
    private boolean tickerRunning;

    // Root / process state
    private volatile boolean rootChecked;
    private volatile boolean rootOk;
    private volatile String rootStatusText = "Root: جاري الفحص...";
    private volatile List<RootShell.Proc> processes = new ArrayList<>();
    private volatile boolean loadingProcesses;
    private volatile boolean processesLoaded;
    private volatile String processError = "";
    private volatile int targetPid = -1;
    private volatile String targetName = "";

    // Memory tab state
    private String memAddress = "";
    private String memLength = "16";
    private String memValue = "";
    private String scanValue = "";
    private String scanRangeStart = "";
    private String scanRangeEnd = "";
    private String dumpLength = "4096";
    private int memType = MemoryPatcher.TYPE_HEX;
    private int scanType = MemoryPatcher.TYPE_DWORD;
    private volatile String memOutput = "";
    private volatile boolean memBusy;

    private static final class ScanState {
        final List<Long> addresses;
        final List<byte[]> values;

        ScanState(List<Long> addresses, List<byte[]> values) {
            this.addresses = addresses == null ? new ArrayList<>() : addresses;
            this.values = values == null ? new ArrayList<>() : values;
        }
    }

    private volatile ScanState scanState = new ScanState(new ArrayList<>(), new ArrayList<>());
    private final Set<Long> selected = new HashSet<>();
    private volatile List<MemoryPatcher.Region> mapsList = new ArrayList<>();
    private final List<MemoryPatcher.Patch> patches = new ArrayList<>();

    private static final class FreezeEntry {
        final int pid;
        final long address;
        final byte[] data;
        final int type;
        volatile boolean active = true;

        FreezeEntry(int pid, long address, byte[] data, int type) {
            this.pid = pid;
            this.address = address;
            this.data = data.clone();
            this.type = type;
        }
    }

    private final List<FreezeEntry> freezes = new ArrayList<>();
    private volatile boolean freezeRunning;
    private Thread freezeThread;

    // Hook tab state
    private static final String[] HOOK_MODE_NAMES = {
            "Const (إرجاع ثابت)", "Log (مراقبة)", "Arg (تعديل معامل)"
    };
    private String hookPkg = "";
    private String hookClass = "";
    private String hookMethod = "";
    private String hookParams = "";
    private String hookArgIndex = "0";
    private String hookValue = "";
    private int hookMode = 0;

    // Native (C++ / ShadowHook) hook state
    private static final String[] NATIVE_RET_NAMES = {"Int", "Float", "Double", "Void"};
    private static final String[] NATIVE_RET_VALUES = {"int", "float", "double", "void"};
    private static final String[] NATIVE_ARG_NAMES = {"Int", "Float", "Double"};
    private static final String[] NATIVE_ARG_VALUES = {"int", "float", "double"};
    private String nativeClass = "";
    private String nativeMethod = "";
    private String nativeArgCount = "-1";
    private String nativeArgIndex = "0";
    private String nativeValue = "";
    private int nativeMode = 0;
    private String nativeLib = "libil2cpp.so";
    private String nativeSymbol = "";
    private int nativeRetType = 0;
    private int nativeArgType = 0;
    private volatile String hookOutput = "";
    private volatile String xposedResult = "";

    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (destroyed || !fpsRunning || !panelOpen || !prefs.showFps() || fpsView == null) {
                fpsRunning = false;
                return;
            }
            frames++;
            long now = System.nanoTime();
            if (fpsWindowStart == 0) fpsWindowStart = now;
            long elapsed = now - fpsWindowStart;
            if (elapsed >= 1_000_000_000L) {
                fps = frames * 1e9 / elapsed;
                frames = 0;
                fpsWindowStart = now;
                if (panelOpen && fpsView != null && prefs.showFps()) {
                    fpsView.setText(String.format(Locale.US, "إطارات العرض: %.0f fps", fps));
                }
            }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (destroyed || !tickerRunning) return;
            if (panelOpen && "Monitor".equals(tab)) rebuildContent();
            if (tickerRunning && !destroyed) handler.postDelayed(this, 2000);
        }
    };

    private final BroadcastReceiver xposedResultReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String text = intent.getStringExtra("text");
            if (text == null || text.isEmpty()) return;
            xposedResult = text;
            String oneLine = text.replace('\n', ' ');
            if (oneLine.length() > 180) oneLine = oneLine.substring(0, 180) + "...";
            log.add("LSPosed: " + oneLine);
            handler.post(() -> {
                if (destroyed) return;
                if (panelOpen && ("Hook".equals(tab) || "Log".equals(tab))) rebuildContent();
            });
        }
    };

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = new Prefs(this);
        log = new LogStore(this);
        hookPkg = prefs.get("hookPkg", "");
        hookClass = prefs.get("hookClass", "");
        hookMethod = prefs.get("hookMethod", "");
        hookParams = prefs.get("hookParams", "");
        hookValue = prefs.get("hookValue", "");
        hookArgIndex = prefs.get("hookArgIndex", "0");
        String modePref = prefs.get("hookMode", "");
        if (modePref.isEmpty()) {
            hookMode = "0".equals(prefs.get("hookConstMode", "1")) ? 1 : 0;
        } else {
            try {
                hookMode = Integer.parseInt(modePref);
            } catch (NumberFormatException e) {
                hookMode = 0;
            }
            if (hookMode < 0 || hookMode > 2) hookMode = 0;
        }
        nativeClass = prefs.get("nativeClass", "");
        nativeMethod = prefs.get("nativeMethod", "");
        nativeArgCount = prefs.get("nativeArgCount", "-1");
        nativeArgIndex = prefs.get("nativeArgIndex", "0");
        nativeValue = prefs.get("nativeValue", "");
        nativeLib = prefs.get("nativeLib", "libil2cpp.so");
        nativeSymbol = prefs.get("nativeSymbol", "");
        try {
            nativeMode = Integer.parseInt(prefs.get("nativeMode", "0"));
        } catch (NumberFormatException e) {
            nativeMode = 0;
        }
        if (nativeMode < 0 || nativeMode > 2) nativeMode = 0;
        try {
            nativeRetType = Integer.parseInt(prefs.get("nativeRetType", "0"));
        } catch (NumberFormatException e) {
            nativeRetType = 0;
        }
        if (nativeRetType < 0 || nativeRetType >= NATIVE_RET_NAMES.length) nativeRetType = 0;
        try {
            nativeArgType = Integer.parseInt(prefs.get("nativeArgType", "0"));
        } catch (NumberFormatException e) {
            nativeArgType = 0;
        }
        if (nativeArgType < 0 || nativeArgType >= NATIVE_ARG_NAMES.length) nativeArgType = 0;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        startForegroundNotification();
        if (!Settings.canDrawOverlays(this)) {
            log.add("Overlay permission missing; service stopped");
            stopSelf();
            return;
        }
        registerResultReceiver();
        addButton();
        log.add("Orbit Mod Menu ready");
        startRootCheck();
        startHookInit();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (buttonParams != null) {
            clampButtonPos();
            safeUpdate(button, buttonParams);
            prefs.btnPos(buttonParams.x, buttonParams.y);
        }
        if (panel != null && panelParams != null) {
            panelParams.width = panelWidth();
            clampPanelPos();
            safeUpdate(panel, panelParams);
            prefs.panelPos(panelParams.x, panelParams.y);
        }
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        tickerRunning = false;
        fpsRunning = false;
        freezeRunning = false;
        if (freezeThread != null) {
            try { freezeThread.interrupt(); } catch (Throwable ignored) { }
            freezeThread = null;
        }
        handler.removeCallbacksAndMessages(null);
        try { Choreographer.getInstance().removeFrameCallback(frameCallback); } catch (Throwable ignored) { }
        try { unregisterReceiver(xposedResultReceiver); } catch (Throwable ignored) { }
        removeView(panel);
        removeView(button);
        panel = null;
        button = null;
        log.add("Floating mod menu closed");
        super.onDestroy();
    }

    private void registerResultReceiver() {
        try {
            IntentFilter f = new IntentFilter(ACTION_XPOSED_RESULT);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(xposedResultReceiver, f, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(xposedResultReceiver, f);
            }
        } catch (Throwable t) {
            log.add("Result receiver failed: " + HookEngine.simpleError(t));
        }
    }

    private void startRootCheck() {
        new Thread(() -> {
            boolean ok = RootShell.isRootAvailable();
            rootOk = ok;
            rootChecked = true;
            rootStatusText = ok
                    ? "Root: متاح (su يعمل) — Memory Patch جاهز"
                    : "Root: غير متاح — يلزم Magisk / KernelSU / APatch للذاكرة";
            log.add(ok ? "Root available" : "Root not available");
            handler.post(() -> {
                if (destroyed) return;
                if (panelOpen) rebuildContent();
                if (ok && !processesLoaded && !loadingProcesses) refreshProcessesAsync();
            });
        }, "orbit-root-check").start();
    }

    private void startHookInit() {
        new Thread(() -> {
            HookEngine.init(getApplicationContext());
            handler.post(() -> {
                if (destroyed) return;
                if (panelOpen) rebuildContent();
            });
        }, "orbit-hook-init").start();
    }

    private void removeView(View v) {
        if (v == null || wm == null) return;
        try { wm.removeView(v); } catch (Exception ignored) { }
    }

    private int overlayType() {
        return Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private void startForegroundNotification() {
        String channelId = "orbit";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(channelId) == null) {
                nm.createNotificationChannel(new NotificationChannel(
                        channelId, "Orbit Mod Menu",
                        NotificationManager.IMPORTANCE_LOW));
            }
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, channelId)
                : new Notification.Builder(this);
        Notification n = b.setContentTitle("Orbit Mod Menu")
                .setContentText("اضغط الزر العائم لفتح قائمة المود")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(1, n,
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(1, n);
            }
        } catch (Exception e) {
            log.add("Foreground start failed: " + e.getClass().getSimpleName());
        }
    }

    // ---------- Screen geometry ----------

    private int screenW() {
        return getResources().getDisplayMetrics().widthPixels;
    }

    private int screenH() {
        return getResources().getDisplayMetrics().heightPixels;
    }

    private int panelWidth() {
        int sw = screenW();
        int w = Math.round(sw * 0.88f * prefs.scale());
        w = Math.min(sw - dp(8), w);
        int minW = Math.min(sw, dp(240));
        return Math.max(minW, w);
    }

    private int contentHeight() {
        int sh = screenH();
        int byScale = Math.round(dp(380) * prefs.scale());
        int max = Math.round(sh * 0.62f);
        return Math.max(dp(180), Math.min(byScale, max));
    }

    private void clampButtonPos() {
        if (buttonParams == null) return;
        int size = buttonParams.width > 0 ? buttonParams.width : dp(prefs.buttonDp());
        buttonParams.x = Prefs.clamp(buttonParams.x, 0, Math.max(0, screenW() - size));
        buttonParams.y = Prefs.clamp(buttonParams.y, 0, Math.max(0, screenH() - size));
    }

    private void clampPanelPos() {
        if (panelParams == null) return;
        int w = panelParams.width > 0 ? panelParams.width : dp(300);
        int h = panel != null && panel.getHeight() > 0 ? panel.getHeight() : dp(320);
        int maxX = Math.max(0, screenW() - w);
        int maxY = Math.max(0, screenH() - Math.min(h, screenH()));
        panelParams.x = Prefs.clamp(panelParams.x, 0, maxX);
        panelParams.y = Prefs.clamp(panelParams.y, 0, maxY);
    }

    private void applyPanelGeometry() {
        if (panelParams == null || panel == null) return;
        panelParams.width = panelWidth();
        clampPanelPos();
        if (contentScroll != null) {
            contentScroll.getLayoutParams().height = contentHeight();
            contentScroll.requestLayout();
        }
        safeUpdate(panel, panelParams);
    }

    // ---------- Floating button ----------

    private void addButton() {
        button = new OrbitButtonView(this);
        button.setColors(prefs.accent(), prefs.accent2());
        int size = dp(prefs.buttonDp());
        buttonParams = new WindowManager.LayoutParams(
                size, size, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        buttonParams.gravity = Gravity.TOP | Gravity.LEFT;
        buttonParams.x = prefs.btnX();
        buttonParams.y = prefs.btnY();
        button.setAlpha(prefs.opacity());
        clampButtonPos();

        button.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = buttonParams.x;
                        startY = buttonParams.y;
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(e.getRawX() - downX);
                        int dy = Math.round(e.getRawY() - downY);
                        if (Math.abs(dx) + Math.abs(dy) > dp(8)) moved = true;
                        if (moved) {
                            buttonParams.x = startX + dx;
                            buttonParams.y = startY + dy;
                            clampButtonPos();
                            safeUpdate(button, buttonParams);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) {
                            togglePanel();
                        } else {
                            if (prefs.snapEdge()) snapButtonToEdge();
                            clampButtonPos();
                            prefs.btnPos(buttonParams.x, buttonParams.y);
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });
        wm.addView(button, buttonParams);
    }

    private void snapButtonToEdge() {
        int screenW = screenW();
        int size = buttonParams.width > 0 ? buttonParams.width : dp(prefs.buttonDp());
        buttonParams.x = buttonParams.x + size / 2 < screenW / 2
                ? dp(6) : screenW - size - dp(6);
        clampButtonPos();
        safeUpdate(button, buttonParams);
    }

    private void safeUpdate(View v, WindowManager.LayoutParams p) {
        if (v == null) return;
        try { wm.updateViewLayout(v, p); } catch (Exception ignored) { }
    }

    private void refreshButton() {
        if (button == null) return;
        button.setColors(prefs.accent(), prefs.accent2());
        button.setAlpha(prefs.opacity());
        int size = dp(prefs.buttonDp());
        buttonParams.width = size;
        buttonParams.height = size;
        clampButtonPos();
        safeUpdate(button, buttonParams);
    }

    // ---------- Panel ----------

    private void togglePanel() {
        if (panelOpen) closePanel();
        else openPanel();
    }

    private void openPanel() {
        if (panel == null) buildPanel();
        if (!panelOpen) {
            if (panelParams == null) return;
            panelParams.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            clampPanelPos();
            try {
                wm.addView(panel, panelParams);
                panelOpen = true;
            } catch (Exception e) {
                panelOpen = false;
                log.add("Panel open failed: " + e.getClass().getSimpleName());
                return;
            }
        }
        if (button != null) button.setOpen(true);
        rebuildContent();
    }

    private void closePanel() {
        if (panel != null) panel.clearFocus();
        removeView(panel);
        panelOpen = false;
        fpsView = null;
        stopFps();
        stopTicker();
        if (panelParams != null) {
            panelParams.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        }
        hideKeyboard();
        if (button != null) button.setOpen(false);
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null && panel != null) {
                imm.hideSoftInputFromWindow(panel.getWindowToken(), 0);
            }
        } catch (Throwable ignored) { }
    }

    private void updatePanelFocusability() {
        if (panel == null || panelParams == null) return;
        View focused = panel.findFocus();
        boolean editing = focused instanceof EditText;
        int old = panelParams.flags;
        if (editing) {
            panelParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        } else {
            panelParams.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        }
        if (old != panelParams.flags) safeUpdate(panel, panelParams);
    }

    private void buildPanel() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = u(14);
        panel.setPadding(pad, pad, pad, pad);
        panel.setAlpha(prefs.opacity());
        applyPanelBackground();

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Orbit Mod Menu", 19f, Color.WHITE, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);
        Button close = smallButton("X", v -> closePanel());
        header.addView(close);
        panel.addView(header);
        makeDraggable(header);

        EditText search = editBox("", "ابحث في الميزات...", InputType.TYPE_CLASS_TEXT, s -> {
            query = s == null ? "" : s.trim().toLowerCase(Locale.US);
            rebuildContent();
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = u(8);
        slp.bottomMargin = u(8);
        search.setLayoutParams(slp);
        panel.addView(search);

        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < TAB_KEYS.length; i++) {
            final String key = TAB_KEYS[i];
            Button b = smallButton(TAB_LABELS[i], v -> {
                tab = key;
                rebuildContent();
            });
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, u(38));
            tlp.rightMargin = u(6);
            b.setLayoutParams(tlp);
            tabs.addView(b);
        }
        tabScroll.addView(tabs);
        panel.addView(tabScroll);

        contentScroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, u(8), 0, u(4));
        contentScroll.addView(content);
        panel.addView(contentScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, contentHeight()));

        panelParams = new WindowManager.LayoutParams(
                panelWidth(), WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        panelParams.gravity = Gravity.TOP | Gravity.LEFT;
        panelParams.x = prefs.panelX();
        panelParams.y = prefs.panelY();
        clampPanelPos();
    }

    private void applyPanelBackground() {
        if (panel == null) return;
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{prefs.bg(), 0xF2141C3A});
        bg.setCornerRadius(u(20));
        bg.setStroke(u(2), prefs.accent());
        panel.setBackground(bg);
        panel.setAlpha(prefs.opacity());
    }

    private void makeDraggable(View handle) {
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = panelParams.x;
                        startY = panelParams.y;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        panelParams.x = startX + Math.round(e.getRawX() - downX);
                        panelParams.y = startY + Math.round(e.getRawY() - downY);
                        clampPanelPos();
                        safeUpdate(panel, panelParams);
                        return true;
                    case MotionEvent.ACTION_UP:
                        clampPanelPos();
                        prefs.panelPos(panelParams.x, panelParams.y);
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private boolean matches(String label) {
        return query.isEmpty() || label.toLowerCase(Locale.US).contains(query);
    }

    private void rebuildContent() {
        if (content == null) return;
        content.removeAllViews();
        fpsView = null;
        switch (tab) {
            case "Memory": buildMemory(); break;
            case "Hook": buildHook(); break;
            case "Process": buildProcess(); break;
            case "Monitor": buildMonitor(); break;
            case "Settings": buildSettings(); break;
            case "Log": buildLog(); break;
            case "About": buildAbout(); break;
            default: buildHome(); break;
        }
        if (content.getChildCount() == 0) {
            content.addView(text("لا توجد ميزة مطابقة للبحث.", 14f, 0xFFB9C6FF, false));
        }
        syncTicker();
        syncFps();
    }

    // ---------- FPS / ticker lifecycle ----------

    private void syncFps() {
        boolean need = panelOpen && !destroyed && prefs.showFps() && fpsView != null;
        if (need && !fpsRunning) {
            fpsRunning = true;
            frames = 0;
            fpsWindowStart = 0;
            Choreographer.getInstance().postFrameCallback(frameCallback);
        } else if (!need && fpsRunning) {
            stopFps();
        }
    }

    private void stopFps() {
        if (!fpsRunning) return;
        fpsRunning = false;
        try { Choreographer.getInstance().removeFrameCallback(frameCallback); } catch (Throwable ignored) { }
    }

    private void syncTicker() {
        boolean need = panelOpen && !destroyed && "Monitor".equals(tab);
        if (need && !tickerRunning) {
            tickerRunning = true;
            handler.postDelayed(ticker, 2000);
        } else if (!need) {
            stopTicker();
        }
        syncFps();
    }

    private void stopTicker() {
        tickerRunning = false;
        handler.removeCallbacks(ticker);
    }

    // ---------- Home ----------

    private void buildHome() {
        if (matches("الحالة status target root hook الهدف")) {
            String target = targetPid > 0
                    ? targetName + " (" + targetPid + ")"
                    : "لم تُختر — افتح تبويب العمليات";
            String s = "الهدف الحالي: " + target
                    + "\n" + rootStatusText
                    + "\n" + HookEngine.summary();
            content.addView(card(text(s, 13.5f, 0xFFD6DEFF, false)));
        }
        if (matches("أزرار سريعة quick actions الذاكرة الهوك العمليات")) {
            LinearLayout box = section("اختصارات سريعة");
            box.addView(fullButton("اختيار لعبة/عملية", v -> { tab = "Process"; rebuildContent(); }));
            box.addView(fullButton("Memory Patch (Root)", v -> { tab = "Memory"; rebuildContent(); }));
            box.addView(fullButton("Hook (LSPosed / Pine / ShadowHook)", v -> { tab = "Hook"; rebuildContent(); }));
            content.addView(box);
        }
        if (matches("display frames fps الإطارات")) {
            fpsView = text(prefs.showFps()
                    ? String.format(Locale.US, "إطارات العرض: %.0f fps", fps)
                    : "إطارات العرض: مخفي (فعّله من الإعدادات)",
                    15f, Color.WHITE, true);
            content.addView(card(fpsView));
        }
        if (matches("battery البطارية")) {
            content.addView(card(text(batteryLine(), 14f, 0xFFD6DEFF, false)));
        }
        if (matches("device الجهاز")) {
            content.addView(card(text(deviceLine(), 14f, 0xFFD6DEFF, false)));
        }
        if (matches("profiles ملفات التعريف")) {
            LinearLayout box = section("ملفات التعريف السريعة (المظهر)");
            for (int slot = 1; slot <= 3; slot++) {
                final int s = slot;
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                Button save = smallButton("حفظ " + s, v -> {
                    prefs.saveProfile(s);
                    log.add("Profile " + s + " saved");
                    rebuildContent();
                });
                Button load = smallButton("تحميل " + s, v -> {
                    prefs.loadProfile(s);
                    refreshButton();
                    applyPanelBackground();
                    applyPanelGeometry();
                    log.add("Profile " + s + " loaded");
                    rebuildContent();
                });
                load.setEnabled(prefs.hasProfile(s));
                save.setLayoutParams(new LinearLayout.LayoutParams(0, u(40), 1f));
                load.setLayoutParams(new LinearLayout.LayoutParams(0, u(40), 1f));
                row.addView(save);
                row.addView(load);
                box.addView(row);
            }
            content.addView(box);
        }
    }

    // ---------- Memory ----------

    private void buildMemory() {
        if (targetPid <= 0) {
            content.addView(card(text(
                    "Memory Patch يعمل على عملية/لعبة محددة.\nاختر العملية أولاً من تبويب العمليات.",
                    14f, 0xFFD6DEFF, false)));
            content.addView(fullButton("الذهاب إلى العمليات", v -> { tab = "Process"; rebuildContent(); }));
            return;
        }
        if (!rootChecked) {
            content.addView(card(text("جاري فحص Root... حاول بعد لحظة.", 14f, 0xFFD6DEFF, false)));
            return;
        }
        if (!rootOk) {
            content.addView(card(text(
                    "Memory Patch يحتاج Root (su).\n"
                            + "ثبّت Magisk أو KernelSU أو APatch، ثم أعد تشغيل Orbit Mod Menu.",
                    14f, 0xFFFFCC80, false)));
            return;
        }

        content.addView(card(text("الهدف: " + targetName + " (" + targetPid + ")"
                + "\n" + rootStatusText, 13.5f, 0xFFD6DEFF, false)));

        if (memBusy) {
            content.addView(card(text("عملية ذاكرة قيد التنفيذ...", 14f, 0xFF00E5FF, true)));
        }
        if (memOutput != null && !memOutput.isEmpty()) {
            LinearLayout outBox = new LinearLayout(this);
            outBox.setOrientation(LinearLayout.VERTICAL);
            TextView out = text(memOutput, 12.5f, 0xFFD6DEFF, false);
            out.setTypeface(Typeface.MONOSPACE);
            outBox.addView(out);
            outBox.addView(smallButton("نسخ الناتج",
                    v -> copyToClipboard("Orbit output", memOutput)));
            content.addView(card(outBox));
        }

        // Clipboard helpers
        if (matches("clipboard copy paste نسخ لصق الحافظة")) {
            LinearLayout box = section("الحافظة — نسخ ولصق");
            LinearLayout row1 = new LinearLayout(this);
            row1.setOrientation(LinearLayout.HORIZONTAL);
            addRowButton(row1, smallButton("نسخ العنوان",
                    v -> copyToClipboard("Orbit address", memAddress)));
            addRowButton(row1, smallButton("لصق في العنوان", v -> {
                String t = clipboardText();
                if (t.trim().isEmpty()) {
                    memOutput = "الحافظة فارغة أو غير متاحة.";
                } else {
                    memAddress = t.trim();
                    memOutput = "تم لصق العنوان: " + memAddress;
                }
                rebuildContent();
            }));
            box.addView(row1);
            LinearLayout row2 = new LinearLayout(this);
            row2.setOrientation(LinearLayout.HORIZONTAL);
            addRowButton(row2, smallButton("نسخ القيمة",
                    v -> copyToClipboard("Orbit value", memValue)));
            addRowButton(row2, smallButton("لصق في القيمة", v -> {
                String t = clipboardText();
                if (t.trim().isEmpty()) {
                    memOutput = "الحافظة فارغة أو غير متاحة.";
                } else {
                    memValue = t.trim();
                    memOutput = "تم لصق القيمة: " + memValue;
                }
                rebuildContent();
            }));
            box.addView(row2);
            content.addView(box);
        }

        // Read
        if (matches("read قراءة memory")) {
            LinearLayout box = section("قراءة الذاكرة — Memory Read");
            box.addView(text("العنوان (hex أو decimal)", 12.5f, 0xFF8FA3D9, false));
            EditText addr = editBox(memAddress, "مثال: 0x7f12345678",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> memAddress = s);
            addWide(box, addr);
            box.addView(text("عدد البايتات (1 - 1024)", 12.5f, 0xFF8FA3D9, false));
            EditText len = editBox(memLength, "16", InputType.TYPE_CLASS_NUMBER, s -> memLength = s);
            addWide(box, len);
            box.addView(fullButton("قراءة وتفسير (HEX + WORD/DWORD/QWORD/FLOAT/DOUBLE)",
                    v -> readMemoryAsync()));
            content.addView(box);
        }

        // Write / patch
        if (matches("write patch كتابة تعديل memory")) {
            LinearLayout box = section("كتابة / Patch — Memory Write");
            box.addView(text("العنوان", 12.5f, 0xFF8FA3D9, false));
            EditText addr = editBox(memAddress, "0x...", InputType.TYPE_CLASS_TEXT, s -> memAddress = s);
            addWide(box, addr);
            box.addView(text("القيمة", 12.5f, 0xFF8FA3D9, false));
            EditText val = editBox(memValue, "مثال HEX: 01 00 A0 E3 · DWORD: 999",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> memValue = s);
            addWide(box, val);
            Button typeBtn = smallButton("النوع: " + MemoryPatcher.TYPE_NAMES[memType], v -> {
                memType = (memType + 1) % MemoryPatcher.TYPE_NAMES.length;
                rebuildContent();
            });
            addWide(box, typeBtn);
            box.addView(text("HEX: بايتات · DWORD: 4 · QWORD: 8 · FLOAT: 4 · DOUBLE: 8",
                    12f, 0xFF8FA3D9, false));
            box.addView(fullButton("تطبيق Patch على العنوان (يحفظ الأصل للاسترجاع)",
                    v -> writeMemoryAsync()));
            int selCount;
            synchronized (selected) { selCount = selected.size(); }
            if (selCount > 0) {
                box.addView(fullButton("تطبيق القيمة على المحدد من النتائج (" + selCount + ")",
                        v -> batchWriteSelectedAsync()));
                box.addView(fullButton("تجميد المحدد على القيمة (" + selCount + ")",
                        v -> freezeSelectedAsync()));
            }
            box.addView(fullButton("تجميد العنوان الحالي على القيمة", v -> freezeCurrentAsync()));
            content.addView(box);
        }

        // Scan + refine
        if (matches("scan بحث فحص filter تصفية memory")) {
            LinearLayout box = section("بحث وتصفية الذاكرة — Memory Scan + Filter");
            box.addView(text("القيمة المطلوب البحث عنها", 12.5f, 0xFF8FA3D9, false));
            EditText sval = editBox(scanValue, "مثال DWORD: 100 أو FLOAT: 12.5",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> scanValue = s);
            addWide(box, sval);
            Button stype = smallButton("نوع البحث: " + MemoryPatcher.TYPE_NAMES[scanType], v -> {
                scanType = (scanType + 1) % MemoryPatcher.TYPE_NAMES.length;
                rebuildContent();
            });
            addWide(box, stype);
            box.addView(text("نطاق الفحص اختياري (hex) — اتركه فارغاً للكل، أو اختر منطقة من maps:",
                    12f, 0xFF8FA3D9, false));
            EditText rs = editBox(scanRangeStart, "بداية النطاق 0x...",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> scanRangeStart = s);
            addWide(box, rs);
            EditText re = editBox(scanRangeEnd, "نهاية النطاق 0x...",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> scanRangeEnd = s);
            addWide(box, re);
            box.addView(text("يفحص مناطق RW حتى 16 MB وأول 2000 نتيجة، ويبدأ بالمناطق المجهولة (heap).",
                    12f, 0xFF8FA3D9, false));
            box.addView(fullButton("بدء بحث جديد (Exact Scan)", v -> scanAsync()));

            ScanState state = scanState;
            final List<Long> results = state.addresses;
            if (!results.isEmpty()) {
                box.addView(text("النتائج: " + results.size()
                                + " عنوان — غيّر القيمة في اللعبة ثم اضغط أحد أزرار التصفية:",
                        13f, Color.WHITE, true));
                LinearLayout r1 = new LinearLayout(this);
                r1.setOrientation(LinearLayout.HORIZONTAL);
                addRowButton(r1, smallButton("تغيّرت", v -> refineScanAsync("changed")));
                addRowButton(r1, smallButton("ثابتة", v -> refineScanAsync("unchanged")));
                box.addView(r1);
                LinearLayout r2 = new LinearLayout(this);
                r2.setOrientation(LinearLayout.HORIZONTAL);
                addRowButton(r2, smallButton("زادت", v -> refineScanAsync("increased")));
                addRowButton(r2, smallButton("نقصت", v -> refineScanAsync("decreased")));
                box.addView(r2);
                LinearLayout r3 = new LinearLayout(this);
                r3.setOrientation(LinearLayout.HORIZONTAL);
                addRowButton(r3, smallButton("تساوي القيمة الحالية", v -> refineScanAsync("equal")));
                addRowButton(r3, smallButton("لا تساوي القيمة", v -> refineScanAsync("not_equal")));
                box.addView(r3);
                LinearLayout r4 = new LinearLayout(this);
                r4.setOrientation(LinearLayout.HORIZONTAL);
                addRowButton(r4, smallButton("تحديد الكل", v -> {
                    synchronized (selected) { selected.addAll(results); }
                    memOutput = "تم تحديد " + results.size() + " عنوان.";
                    rebuildContent();
                }));
                addRowButton(r4, smallButton("إلغاء التحديد", v -> {
                    synchronized (selected) { selected.clear(); }
                    memOutput = "تم إلغاء التحديد.";
                    rebuildContent();
                }));
                box.addView(r4);
                LinearLayout r5 = new LinearLayout(this);
                r5.setOrientation(LinearLayout.HORIZONTAL);
                addRowButton(r5, smallButton("نسخ عناوين المحدد", v -> {
                    List<Long> copy;
                    synchronized (selected) { copy = new ArrayList<>(selected); }
                    copyToClipboard("Orbit selected addresses", joinAddresses(copy));
                    memOutput = "تم نسخ " + copy.size() + " عنوان محدد.";
                    rebuildContent();
                }));
                addRowButton(r5, smallButton("نسخ كل العناوين", v -> {
                    copyToClipboard("Orbit all addresses", joinAddresses(results));
                    memOutput = "تم نسخ " + results.size() + " عنوان.";
                    rebuildContent();
                }));
                box.addView(r5);
                box.addView(smallButton("مسح النتائج", v -> {
                    scanState = new ScanState(new ArrayList<>(), new ArrayList<>());
                    synchronized (selected) { selected.clear(); }
                    memOutput = "تم مسح نتائج البحث.";
                    rebuildContent();
                }));

                int shown = 0;
                final int maxShow = 120;
                for (int i = 0; i < results.size() && shown < maxShow; i++) {
                    final Long address = results.get(i);
                    if (address == null) continue;
                    final int idx = i;
                    shown++;
                    String label = String.format(Locale.US, "0x%x", address);
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    CheckBox cb = new CheckBox(this);
                    synchronized (selected) { cb.setChecked(selected.contains(address)); }
                    cb.setTextColor(Color.WHITE);
                    cb.setOnCheckedChangeListener((v, checked) -> {
                        synchronized (selected) {
                            if (checked) selected.add(address);
                            else selected.remove(address);
                        }
                    });
                    row.addView(cb);
                    Button addrBtn = smallButton(label, v -> {
                        memAddress = label;
                        memType = scanType;
                        memValue = scanValue;
                        memOutput = "تم اختيار العنوان " + label
                                + " — عدّل القيمة ثم اضغط تطبيق Patch أو تجميد.";
                        rebuildContent();
                    });
                    addRowButton(row, addrBtn);
                    byte[] val = idx < state.values.size() ? state.values.get(idx) : null;
                    TextView vtxt = text(val == null ? "" : MemoryPatcher.toHex(val),
                            10.5f, 0xFF8FA3D9, false);
                    vtxt.setSingleLine(true);
                    row.addView(vtxt);
                    box.addView(row);
                }
                if (results.size() > shown) {
                    box.addView(text("تظهر أول " + shown + " نتيجة من " + results.size()
                            + ". استخدم التصفية لتقليل العدد.", 12f, 0xFF8FA3D9, false));
                }
            } else {
                box.addView(text("لا توجد نتائج بعد. ابدأ بحثاً جديداً ثم صفِّ النتائج بعد تغيّر القيمة في اللعبة.",
                        12.5f, 0xFF8FA3D9, false));
            }
            content.addView(box);
        }

        // Dump
        if (matches("dump سحب حفظ memory")) {
            LinearLayout box = section("سحب الذاكرة — Memory Dump");
            box.addView(text("يستخدم عنوان القراءة/الكتابة أعلاه ("
                            + (memAddress.isEmpty() ? "غير محدد" : memAddress) + ").",
                    12.5f, 0xFF8FA3D9, false));
            box.addView(text("عدد البايتات لحفظها (1 - 33554432)", 12.5f, 0xFF8FA3D9, false));
            EditText dl = editBox(dumpLength, "4096", InputType.TYPE_CLASS_NUMBER,
                    s -> dumpLength = s);
            addWide(box, dl);
            box.addView(fullButton("حفظ Dump إلى Download/OrbitDumps", v -> dumpMemoryAsync()));
            content.addView(box);
        }

        // Memory maps
        if (matches("maps regions خرائط مناطق")) {
            LinearLayout box = section("مناطق الذاكرة — /proc/pid/maps");
            box.addView(fullButton("جلب مناطق الذاكرة", v -> loadMapsAsync()));
            List<MemoryPatcher.Region> maps = mapsList;
            if (!maps.isEmpty()) {
                StringBuilder all = new StringBuilder();
                int rw = 0;
                for (MemoryPatcher.Region reg : maps) {
                    all.append(String.format(Locale.US, "%x-%x %s %s\n",
                            reg.start, reg.end, reg.perms, reg.path));
                    if (reg.perms != null && reg.perms.length() >= 2
                            && reg.perms.charAt(0) == 'r' && reg.perms.charAt(1) == 'w') {
                        rw++;
                    }
                }
                box.addView(text("إجمالي المناطق: " + maps.size() + " — RW: " + rw
                        + "\nاضغط منطقة لتعيين عنوانها كنطاق فحص.", 12.5f, 0xFF8FA3D9, false));
                box.addView(smallButton("نسخ كل maps",
                        v -> copyToClipboard("Orbit maps", all.toString())));
                int shown = 0;
                for (final MemoryPatcher.Region reg : maps) {
                    if (shown >= 80) break;
                    if (reg.perms == null || reg.perms.length() < 2) continue;
                    if (reg.perms.charAt(0) != 'r' || reg.perms.charAt(1) != 'w') continue;
                    shown++;
                    String path = reg.path == null ? "" : reg.path;
                    if (path.length() > 36) {
                        path = "..." + path.substring(path.length() - 33);
                    }
                    String label = String.format(Locale.US, "0x%x - 0x%x  %s  %d KB  %s",
                            reg.start, reg.end, reg.perms, reg.size() / 1024L, path);
                    Button b = smallButton(label, v -> {
                        String startHex = String.format(Locale.US, "0x%x", reg.start);
                        String endHex = String.format(Locale.US, "0x%x", reg.end);
                        memAddress = startHex;
                        scanRangeStart = startHex;
                        scanRangeEnd = endHex;
                        memOutput = "تم تعيين المنطقة " + startHex + " - " + endHex
                                + "\nاضغط «بدء بحث جديد» لفحص هذه المنطقة فقط.";
                        rebuildContent();
                    });
                    addWide(box, b);
                }
                if (shown >= 80) {
                    box.addView(text("تظهر أول 80 منطقة RW.", 12f, 0xFF8FA3D9, false));
                }
            }
            content.addView(box);
        }

        // Freeze
        if (matches("freeze تجميد")) {
            LinearLayout box = section("التجميد — Freeze (إعادة كتابة القيمة دورياً)");
            List<FreezeEntry> local = new ArrayList<>();
            synchronized (freezes) {
                for (FreezeEntry f : freezes) {
                    if (f.active) local.add(f);
                }
            }
            if (local.isEmpty()) {
                box.addView(text("لا يوجد تجميد نشط. حدد عنواناً أو نتائج ثم اضغط «تجميد».",
                        12.5f, 0xFF8FA3D9, false));
            } else {
                box.addView(text("العناصر المجمّدة (" + local.size()
                        + ") — الحلقة تكتب كل ~400ms:", 13f, Color.WHITE, true));
                for (final FreezeEntry f : local) {
                    TextView info = text(String.format(Locale.US, "%s — 0x%x = %s",
                            f.pid == targetPid ? "الهدف" : ("PID " + f.pid),
                            f.address, MemoryPatcher.toHex(f.data)),
                            12f, 0xFFD6DEFF, false);
                    info.setTypeface(Typeface.MONOSPACE);
                    box.addView(info);
                    box.addView(smallButton("إيقاف تجميد 0x" + Long.toHexString(f.address),
                            v -> removeFreeze(f)));
                }
                box.addView(fullButton("إيقاف كل التجميد", v -> stopAllFreezes()));
            }
            content.addView(box);
        }

        // Applied patches
        if (matches("patches restore استرجاع")) {
            LinearLayout box = section("Patch المطبّقة على الهدف الحالي");
            List<MemoryPatcher.Patch> local = new ArrayList<>();
            synchronized (patches) {
                for (MemoryPatcher.Patch p : patches) {
                    if (p.pid == targetPid && p.active) local.add(p);
                }
            }
            if (local.isEmpty()) {
                box.addView(text("لا توجد Patch نشطة لهذا الهدف.", 13f, 0xFF8FA3D9, false));
            } else {
                for (final MemoryPatcher.Patch p : local) {
                    TextView info = text(String.format(Locale.US,
                            "0x%x\nالأصلي: %s\nالجديد: %s",
                            p.address, MemoryPatcher.toHex(p.original),
                            MemoryPatcher.toHex(p.patched)),
                            12.5f, 0xFFD6DEFF, false);
                    info.setTypeface(Typeface.MONOSPACE);
                    box.addView(info);
                    box.addView(fullButton("استرجاع 0x" + Long.toHexString(p.address),
                            v -> restorePatchAsync(p)));
                }
                box.addView(fullButton("استرجاع كل Patch الهدف", v -> restoreAllAsync()));
            }
            content.addView(box);
        }
    }

    private void addRowButton(LinearLayout row, Button b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, u(40), 1f);
        lp.setMargins(u(2), u(2), u(2), u(2));
        row.addView(b, lp);
    }

    private static String joinAddresses(List<Long> addresses) {
        StringBuilder sb = new StringBuilder();
        for (Long a : addresses) {
            if (a == null) continue;
            sb.append(String.format(Locale.US, "0x%x", a)).append('\n');
        }
        return sb.toString().trim();
    }

    private void copyToClipboard(String label, String value) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm == null) return;
            cm.setPrimaryClip(ClipData.newPlainText(label, value == null ? "" : value));
            log.add("Clipboard copy: " + label);
        } catch (Throwable ignored) { }
    }

    private String clipboardText() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return "";
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return "";
            CharSequence cs = clip.getItemAt(0).coerceToText(this);
            return cs == null ? "" : cs.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static int compareValues(byte[] oldVal, byte[] newVal, int type) {
        if (oldVal == null || newVal == null || oldVal.length != newVal.length) return -999;
        if (type == MemoryPatcher.TYPE_DWORD && oldVal.length >= 4) {
            ByteBuffer a = ByteBuffer.wrap(oldVal).order(ByteOrder.LITTLE_ENDIAN);
            ByteBuffer b = ByteBuffer.wrap(newVal).order(ByteOrder.LITTLE_ENDIAN);
            return Integer.compare(a.getInt(0), b.getInt(0));
        }
        if (type == MemoryPatcher.TYPE_QWORD && oldVal.length >= 8) {
            ByteBuffer a = ByteBuffer.wrap(oldVal).order(ByteOrder.LITTLE_ENDIAN);
            ByteBuffer b = ByteBuffer.wrap(newVal).order(ByteOrder.LITTLE_ENDIAN);
            return Long.compare(a.getLong(0), b.getLong(0));
        }
        if (type == MemoryPatcher.TYPE_FLOAT && oldVal.length >= 4) {
            ByteBuffer a = ByteBuffer.wrap(oldVal).order(ByteOrder.LITTLE_ENDIAN);
            ByteBuffer b = ByteBuffer.wrap(newVal).order(ByteOrder.LITTLE_ENDIAN);
            return Float.compare(a.getFloat(0), b.getFloat(0));
        }
        if (type == MemoryPatcher.TYPE_DOUBLE && oldVal.length >= 8) {
            ByteBuffer a = ByteBuffer.wrap(oldVal).order(ByteOrder.LITTLE_ENDIAN);
            ByteBuffer b = ByteBuffer.wrap(newVal).order(ByteOrder.LITTLE_ENDIAN);
            return Double.compare(a.getDouble(0), b.getDouble(0));
        }
        for (int i = 0; i < oldVal.length; i++) {
            int x = oldVal[i] & 0xFF;
            int y = newVal[i] & 0xFF;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }

    private boolean ensureMemoryReady() {
        if (memBusy) {
            memOutput = "عملية ذاكرة قيد التنفيذ...";
            rebuildContent();
            return false;
        }
        if (targetPid <= 0) {
            memOutput = "اختر عملية/لعبة من تبويب العمليات أولاً.";
            rebuildContent();
            return false;
        }
        if (!rootChecked) {
            memOutput = "جاري فحص Root... حاول بعد لحظة.";
            rebuildContent();
            return false;
        }
        if (!rootOk) {
            memOutput = "Memory Patch يحتاج Root (su).";
            rebuildContent();
            return false;
        }
        return true;
    }

    private void readMemoryAsync() {
        if (!ensureMemoryReady()) return;
        final long address;
        final int length;
        try {
            address = MemoryPatcher.parseAddress(memAddress);
            length = Integer.parseInt(memLength.trim());
            if (length < 1 || length > 1024) {
                throw new IllegalArgumentException("الطول يجب أن يكون بين 1 و 1024");
            }
        } catch (Throwable t) {
            memOutput = "خطأ: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            rebuildContent();
            return;
        }
        final int pid = targetPid;
        memBusy = true;
        memOutput = "جاري القراءة...";
        rebuildContent();
        new Thread(() -> {
            String out;
            try {
                byte[] data = MemoryPatcher.readMemory(pid, address, length);
                out = MemoryPatcher.formatHexDump(address, data) + MemoryPatcher.interpret(data);
                log.add("Memory read 0x" + Long.toHexString(address) + " (" + length + "B)");
            } catch (Throwable t) {
                out = "فشل القراءة: " + HookEngine.simpleError(t);
                log.add("Memory read failed: " + HookEngine.simpleError(t));
            }
            memBusy = false;
            memOutput = out;
            handler.post(() -> {
                if (!destroyed && panelOpen && "Memory".equals(tab)) rebuildContent();
            });
        }, "orbit-mem-read").start();
    }

    private void writeMemoryAsync() {
        if (!ensureMemoryReady()) return;
        final long address;
        final byte[] data;
        try {
            address = MemoryPatcher.parseAddress(memAddress);
            data = MemoryPatcher.encodeValue(memValue, memType);
            if (data.length == 0 || data.length > MemoryPatcher.MAX_WRITE) {
                throw new IllegalArgumentException("حجم البيانات غير صالح");
            }
        } catch (Throwable t) {
            memOutput = "خطأ: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            rebuildContent();
            return;
        }
        final int pid = targetPid;
        memBusy = true;
        memOutput = "جاري قراءة القيمة الأصلية ثم الكتابة...";
        rebuildContent();
        new Thread(() -> {
            String out;
            try {
                byte[] original = MemoryPatcher.readMemory(pid, address, data.length);
                if (Arrays.equals(original, data)) {
                    out = "القيمة الحالية مطابقة بالفعل: " + MemoryPatcher.toHex(data);
                } else {
                    MemoryPatcher.writeMemory(pid, address, data);
                    synchronized (patches) {
                        patches.add(new MemoryPatcher.Patch(pid, address, original, data));
                    }
                    out = "تم Patch العنوان 0x" + Long.toHexString(address)
                            + "\nالأصلي: " + MemoryPatcher.toHex(original)
                            + "\nالجديد: " + MemoryPatcher.toHex(data);
                    log.add("Memory patch 0x" + Long.toHexString(address) + " = " + MemoryPatcher.toHex(data));
                }
            } catch (Throwable t) {
                out = "فشل الكتابة: " + HookEngine.simpleError(t);
                log.add("Memory write failed: " + HookEngine.simpleError(t));
            }
            memBusy = false;
            memOutput = out;
            handler.post(() -> {
                if (!destroyed && panelOpen && "Memory".equals(tab)) rebuildContent();
            });
        }, "orbit-mem-write").start();
    }

    private void batchWriteSelectedAsync() {
        if (!ensureMemoryReady()) return;
        final List<Long> addrs;
        synchronized (selected) { addrs = new ArrayList<>(selected); }
        if (addrs.isEmpty()) {
            memOutput = "لم تحدد أي عنوان من نتائج البحث.";
            rebuildContent();
            return;
        }
        final byte[] data;
        try {
            data = MemoryPatcher.encodeValue(memValue, memType);
            if (data.length == 0 || data.length > MemoryPatcher.MAX_WRITE) {
                throw new IllegalArgumentException("حجم البيانات غير صالح");
            }
        } catch (Throwable t) {
            memOutput = "خطأ: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            rebuildContent();
            return;
        }
        final int pid = targetPid;
        memBusy = true;
        memOutput = "جاري تعديل " + addrs.size() + " عنوان...";
        rebuildContent();
        new Thread(() -> {
            String out;
            try {
                List<byte[]> originals = MemoryPatcher.readBatch(pid, addrs, data.length);
                List<MemoryPatcher.BatchOp> ops = new ArrayList<>();
                for (Long a : addrs) ops.add(new MemoryPatcher.BatchOp(a, data));
                List<Long> failed = MemoryPatcher.writeOps(pid, ops, true);
                Set<Long> failedSet = new HashSet<>(failed);
                int changed = 0;
                synchronized (patches) {
                    for (int i = 0; i < addrs.size(); i++) {
                        Long a = addrs.get(i);
                        if (a == null || failedSet.contains(a)) continue;
                        byte[] orig = i < originals.size() ? originals.get(i) : null;
                        if (orig == null) continue;
                        if (!Arrays.equals(orig, data)) {
                            patches.add(new MemoryPatcher.Patch(pid, a, orig, data));
                        }
                        changed++;
                    }
                }
                out = "تم تعديل " + changed + " من " + addrs.size() + " عنوان"
                        + (failed.isEmpty() ? "" : (" — فشل " + failed.size() + ": "
                        + joinAddresses(failed).replace('\n', ' ')));
                log.add("Memory batch write: " + changed + "/" + addrs.size());
            } catch (Throwable t) {
                out = "فشل التعديل الجماعي: " + HookEngine.simpleError(t);
                log.add("Memory batch write failed: " + HookEngine.simpleError(t));
            }
            memBusy = false;
            memOutput = out;
            handler.post(() -> {
                if (!destroyed && panelOpen && "Memory".equals(tab)) rebuildContent();
            });
        }, "orbit-mem-batch").start();
    }

    private void scanAsync() {
        if (!ensureMemoryReady()) return;
        final byte[] pattern;
        final long rangeStart;
        final long rangeEnd;
        try {
            pattern = MemoryPatcher.encodeValue(scanValue, scanType);
            if (pattern.length == 0 || pattern.length > MemoryPatcher.MAX_PATTERN) {
                throw new IllegalArgumentException("طول النمط غير صالح");
            }
            rangeStart = scanRangeStart == null || scanRangeStart.trim().isEmpty()
                    ? 0L : MemoryPatcher.parseAddress(scanRangeStart);
            rangeEnd = scanRangeEnd == null || scanRangeEnd.trim().isEmpty()
                    ? Long.MAX_VALUE : MemoryPatcher.parseAddress(scanRangeEnd);
            if (rangeStart > 0 && rangeEnd != Long.MAX_VALUE && rangeEnd <= rangeStart) {
                throw new IllegalArgumentException("نهاية النطاق يجب أن تكون أكبر من بدايته");
            }
        } catch (Throwable t) {
            memOutput = "خطأ: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            rebuildContent();
            return;
        }
        final int pid = targetPid;
        memBusy = true;
        memOutput = "جاري فحص الذاكرة...";
        scanState = new ScanState(new ArrayList<>(), new ArrayList<>());
        synchronized (selected) { selected.clear(); }
        rebuildContent();
        new Thread(() -> {
            String out;
            try {
                MemoryPatcher.ScanResult sr = MemoryPatcher.scan(
                        pid, pattern, 2000, 16L * 1024L * 1024L, rangeStart, rangeEnd);
                List<byte[]> values = new ArrayList<>();
                for (int i = 0; i < sr.addresses.size(); i++) values.add(pattern.clone());
                scanState = new ScanState(sr.addresses, values);
                out = "نتائج الفحص: " + sr.addresses.size()
                        + "\nفُحص " + (sr.bytesScanned / 1024L) + " KB في "
                        + sr.regionsScanned + " منطقة قابلة للكتابة"
                        + (rangeStart > 0 || rangeEnd != Long.MAX_VALUE ? "\nداخل النطاق المحدد" : "")
                        + (sr.addresses.isEmpty() ? "\nجرّب قيمة مختلفة أو نوعاً آخر." : "");
                log.add("Memory scan: " + sr.addresses.size() + " hits");
            } catch (Throwable t) {
                out = "فشل الفحص: " + HookEngine.simpleError(t);
                log.add("Memory scan failed: " + HookEngine.simpleError(t));
            }
            memBusy = false;
            memOutput = out;
            handler.post(() -> {
                if (!destroyed && panelOpen && "Memory".equals(tab)) rebuildContent();
            });
        }, "orbit-mem-scan").start();
    }

    private void refineScanAsync(final String mode) {
        if (!ensureMemoryReady()) return;
        final ScanState state = scanState;
        if (state.addresses.isEmpty()) {
            memOutput = "لا توجد نتائج لتصفيتها.";
            rebuildContent();
            return;
        }
        final List<Long> addrs = new ArrayList<>(state.addresses);
        final List<byte[]> oldVals = new ArrayList<>(state.values);
        int len = 0;
        for (byte[] v : oldVals) {
            if (v != null && v.length > 0) { len = v.length; break; }
        }
        if (len <= 0) {
            memOutput = "لا توجد قيم محفوظة للتصفية — أعد البحث.";
            rebuildContent();
            return;
        }
        final byte[] pattern;
        try {
            pattern = MemoryPatcher.encodeValue(scanValue, scanType);
            if (("equal".equals(mode) || "not_equal".equals(mode))
                    && pattern.length != len) {
                throw new IllegalArgumentException("القيمة الحالية لا تطابق طول نتائج البحث ("
                        + len + " بايت)");
            }
        } catch (Throwable t) {
            memOutput = "خطأ: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            rebuildContent();
            return;
        }
        final int pid = targetPid;
        final int readLen = len;
        memBusy = true;
        memOutput = "جاري تصفية النتائج (" + mode + ")...";
        rebuildContent();
        new Thread(() -> {
            String out;
            try {
                List<byte[]> now = MemoryPatcher.readBatch(pid, addrs, readLen);
                List<Long> newAddrs = new ArrayList<>();
                List<byte[]> newVals = new ArrayList<>();
                for (int i = 0; i < addrs.size(); i++) {
                    Long a = addrs.get(i);
                    byte[] oldV = i < oldVals.size() ? oldVals.get(i) : null;
                    byte[] newV = i < now.size() ? now.get(i) : null;
                    if (a == null || oldV == null || newV == null) continue;
                    boolean keep = false;
                    if ("changed".equals(mode)) {
                        keep = !Arrays.equals(oldV, newV);
                    } else if ("unchanged".equals(mode)) {
                        keep = Arrays.equals(oldV, newV);
                    } else if ("increased".equals(mode)) {
                        int c = compareValues(oldV, newV, scanType);
                        keep = c != -999 && c > 0;
                    } else if ("decreased".equals(mode)) {
                        int c = compareValues(oldV, newV, scanType);
                        keep = c != -999 && c < 0;
                    } else if ("equal".equals(mode)) {
                        keep = Arrays.equals(newV, pattern);
                    } else if ("not_equal".equals(mode)) {
                        keep = !Arrays.equals(newV, pattern);
                    }
                    if (keep) {
                        newAddrs.add(a);
                        newVals.add(newV);
                    }
                }
                final ScanState ns = new ScanState(newAddrs, newVals);
                scanState = ns;
                out = "نتيجة التصفية (" + mode + "): " + newAddrs.size()
                        + " من " + addrs.size()
                        + (newAddrs.isEmpty() ? "\nجرّب قيمة/بحثاً جديداً أو غيّر اللعبة." : "");
                log.add("Memory refine " + mode + ": " + newAddrs.size() + "/" + addrs.size());
                final Set<Long> keepSet = new HashSet<>(newAddrs);
                handler.post(() -> {
                    synchronized (selected) { selected.retainAll(keepSet); }
                    if (!destroyed && panelOpen && "Memory".equals(tab)) rebuildContent();
                });
            } catch (Throwable t) {
                out = "فشل التصفية: " + HookEngine.simpleError(t);
                log.add("Memory refine failed: " + HookEngine.simpleError(t));
            }
            memBusy = false;
            memOutput = out;
            handler.post(() -> {
                if (!destroyed && panelOpen && "Memory".equals(tab)) rebuildContent();
            });
        }, "orbit-mem-refine").start();
    }

    private void dumpMemoryAsync() {
        if (!ensureMemoryReady()) return;
        final long address;
        final int length;
        try {
            address = MemoryPatcher.parseAddress(memAddress);
            length = Integer.parseInt(dumpLength.trim());
            if (length < 1 || length > MemoryPatcher.MAX_DUMP) {
                throw new IllegalArgumentException("طول Dump يجب أن يكون بين 1 و "
                        + MemoryPatcher.MAX_DUMP);
            }
        } catch (Throwable t) {
            memOutput = "خطأ: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            rebuildContent();
            return;
        }
        final int pid = targetPid;
        memBusy = true;
        memOutput = "جاري حفظ Dump (" + length + " بايت)...";
        rebuildContent();
        new Thread(() -> {
            String out;
            try {
                String path = MemoryPatcher.dumpMemory(pid, address, length);
                out = "تم حفظ Dump:\n" + path + "\nالعنوان: 0x" + Long.toHexString(address)
                        + "\nالحجم: " + length + " بايت";
                log.add("Memory dump " + path);
            } catch (Throwable t) {
                out = "فشل حفظ Dump: " + HookEngine.simpleError(t);
                log.add("Memory dump failed: " + HookEngine.simpleError(t));
            }
            memBusy = false;
            memOutput = out;
            handler.post(() -> {
                if (!destroyed && panelOpen && "Memory".equals(tab)) rebuildContent();
            });
        }, "orbit-mem-dump").start();
    }

    private void loadMapsAsync() {
        if (!ensureMemoryReady()) return;
        final int pid = targetPid;
        memBusy = true;
        memOutput = "جاري جلب مناطق الذاكرة (maps)...";
        rebuildContent();
        new Thread(() -> {
            String out;
            try {
                List<MemoryPatcher.Region> list = MemoryPatcher.readMaps(pid);
                mapsList = list;
                int rw = 0;
                for (MemoryPatcher.Region reg : list) {
                    if (reg.perms != null && reg.perms.length() >= 2
                            && reg.perms.charAt(0) == 'r' && reg.perms.charAt(1) == 'w') {
                        rw++;
                    }
                }
                out = "مناطق الذاكرة: " + list.size() + " (RW: " + rw + ")";
                log.add("Memory maps: " + list.size());
            } catch (Throwable t) {
                out = "فشل جلب maps: " + HookEngine.simpleError(t);
                log.add("Memory maps failed: " + HookEngine.simpleError(t));
            }
            memBusy = false;
            memOutput = out;
            handler.post(() -> {
                if (!destroyed && panelOpen && "Memory".equals(tab)) rebuildContent();
            });
        }, "orbit-mem-maps").start();
    }

    private void addFreezes(List<Long> addresses, byte[] data, int type) {
        if (addresses == null || addresses.isEmpty()) return;
        int pid = targetPid;
        int added = 0;
        synchronized (freezes) {
            for (Long a : addresses) {
                if (a == null) continue;
                for (int i = freezes.size() - 1; i >= 0; i--) {
                    FreezeEntry old = freezes.get(i);
                    if (old.pid == pid && old.address == a) freezes.remove(i);
                }
                freezes.add(new FreezeEntry(pid, a, data, type));
                added++;
            }
        }
        startFreezeLoop();
        memOutput = "تم تفعيل التجميد على " + added + " عنوان بقيمة "
                + MemoryPatcher.toHex(data);
        log.add("Freeze add: " + added);
        rebuildContent();
    }

    private void freezeCurrentAsync() {
        if (memBusy) {
            memOutput = "عملية ذاكرة قيد التنفيذ...";
            rebuildContent();
            return;
        }
        if (targetPid <= 0 || !rootOk) {
            memOutput = !rootOk ? "Memory Patch يحتاج Root (su)." : "اختر عملية أولاً.";
            rebuildContent();
            return;
        }
        try {
            long address = MemoryPatcher.parseAddress(memAddress);
            byte[] data = MemoryPatcher.encodeValue(memValue, memType);
            if (data.length == 0 || data.length > MemoryPatcher.MAX_WRITE) {
                throw new IllegalArgumentException("حجم البيانات غير صالح");
            }
            List<Long> one = new ArrayList<>();
            one.add(address);
            addFreezes(one, data, memType);
        } catch (Throwable t) {
            memOutput = "خطأ: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            rebuildContent();
        }
    }

    private void freezeSelectedAsync() {
        if (memBusy) {
            memOutput = "عملية ذاكرة قيد التنفيذ...";
            rebuildContent();
            return;
        }
        if (targetPid <= 0 || !rootOk) {
            memOutput = !rootOk ? "Memory Patch يحتاج Root (su)." : "اختر عملية أولاً.";
            rebuildContent();
            return;
        }
        List<Long> addrs;
        synchronized (selected) { addrs = new ArrayList<>(selected); }
        if (addrs.isEmpty()) {
            memOutput = "لم تحدد أي عنوان من نتائج البحث.";
            rebuildContent();
            return;
        }
        try {
            byte[] data = MemoryPatcher.encodeValue(memValue, memType);
            if (data.length == 0 || data.length > MemoryPatcher.MAX_WRITE) {
                throw new IllegalArgumentException("حجم البيانات غير صالح");
            }
            addFreezes(addrs, data, memType);
        } catch (Throwable t) {
            memOutput = "خطأ: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
            rebuildContent();
        }
    }

    private void startFreezeLoop() {
        if (freezeRunning) return;
        freezeRunning = true;
        freezeThread = new Thread(() -> {
            while (freezeRunning && !destroyed) {
                List<FreezeEntry> active = new ArrayList<>();
                synchronized (freezes) {
                    for (FreezeEntry f : freezes) {
                        if (f.active) active.add(f);
                    }
                }
                if (!active.isEmpty()) {
                    Map<Integer, List<MemoryPatcher.BatchOp>> byPid = new LinkedHashMap<>();
                    for (FreezeEntry f : active) {
                        List<MemoryPatcher.BatchOp> ops = byPid.get(f.pid);
                        if (ops == null) {
                            ops = new ArrayList<>();
                            byPid.put(f.pid, ops);
                        }
                        ops.add(new MemoryPatcher.BatchOp(f.address, f.data));
                    }
                    for (Map.Entry<Integer, List<MemoryPatcher.BatchOp>> e : byPid.entrySet()) {
                        try {
                            MemoryPatcher.writeOps(e.getKey(), e.getValue(), false);
                        } catch (Throwable ignored) { }
                    }
                }
                try {
                    Thread.sleep(active.isEmpty() ? 800 : 400);
                } catch (InterruptedException ie) {
                    break;
                }
            }
            freezeRunning = false;
        }, "orbit-freeze");
        freezeThread.setDaemon(true);
        freezeThread.start();
    }

    private void removeFreeze(FreezeEntry f) {
        if (f == null) return;
        f.active = false;
        synchronized (freezes) { freezes.remove(f); }
        memOutput = "تم إيقاف تجميد 0x" + Long.toHexString(f.address);
        log.add("Freeze remove 0x" + Long.toHexString(f.address));
        rebuildContent();
    }

    private void stopAllFreezes() {
        synchronized (freezes) {
            for (FreezeEntry f : freezes) f.active = false;
            freezes.clear();
        }
        memOutput = "تم إيقاف كل التجميد.";
        log.add("Freeze stop all");
        rebuildContent();
    }

    private void restorePatchAsync(MemoryPatcher.Patch patch) {
        if (patch == null) return;
        if (memBusy) {
            memOutput = "عملية ذاكرة قيد التنفيذ...";
            rebuildContent();
            return;
        }
        if (!rootOk) {
            memOutput = "Root غير متاح.";
            rebuildContent();
            return;
        }
        memBusy = true;
        memOutput = "جاري الاسترجاع...";
        rebuildContent();
        new Thread(() -> {
            String out;
            try {
                MemoryPatcher.writeMemory(patch.pid, patch.address, patch.original);
                patch.active = false;
                out = "تم استرجاع 0x" + Long.toHexString(patch.address);
                log.add("Memory restore 0x" + Long.toHexString(patch.address));
            } catch (Throwable t) {
                out = "فشل الاسترجاع: " + HookEngine.simpleError(t);
                log.add("Memory restore failed: " + HookEngine.simpleError(t));
            }
            memBusy = false;
            memOutput = out;
            handler.post(() -> {
                if (!destroyed && panelOpen && "Memory".equals(tab)) rebuildContent();
            });
        }, "orbit-mem-restore").start();
    }

    private void restoreAllAsync() {
        if (memBusy) return;
        if (!rootOk) {
            memOutput = "Root غير متاح.";
            rebuildContent();
            return;
        }
        final int pid = targetPid;
        memBusy = true;
        memOutput = "جاري استرجاع كل Patch الهدف...";
        rebuildContent();
        new Thread(() -> {
            int restored = 0;
            int failed = 0;
            List<MemoryPatcher.Patch> local = new ArrayList<>();
            synchronized (patches) {
                for (MemoryPatcher.Patch p : patches) {
                    if (p.pid == pid && p.active) local.add(p);
                }
            }
            for (MemoryPatcher.Patch p : local) {
                try {
                    MemoryPatcher.writeMemory(p.pid, p.address, p.original);
                    p.active = false;
                    restored++;
                } catch (Throwable t) {
                    failed++;
                }
            }
            memBusy = false;
            memOutput = "تم استرجاع " + restored + " Patch"
                    + (failed > 0 ? "، وفشل " + failed : "");
            log.add("Memory restore all: " + restored + " ok, " + failed + " failed");
            handler.post(() -> {
                if (!destroyed && panelOpen && "Memory".equals(tab)) rebuildContent();
            });
        }, "orbit-mem-restore-all").start();
    }

    // ---------- Hook ----------

    private void buildHook() {
        content.addView(card(text("محركات الهوك في هذه العملية:\n" + HookEngine.summary(),
                13f, 0xFFD6DEFF, false)));

        if (xposedResult != null && !xposedResult.isEmpty()) {
            LinearLayout res = new LinearLayout(this);
            res.setOrientation(LinearLayout.VERTICAL);
            TextView rt = text("آخر نتيجة من وحدة LSPosed:\n" + xposedResult,
                    12.5f, 0xFFD6DEFF, false);
            rt.setTypeface(Typeface.MONOSPACE);
            res.addView(rt);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            addRowButton(row, smallButton("نسخ النتيجة",
                    v -> copyToClipboard("LSPosed result", xposedResult)));
            addRowButton(row, smallButton("مسح النتيجة", v -> {
                xposedResult = "";
                rebuildContent();
            }));
            res.addView(row);
            content.addView(card(res));
        }

        if (matches("pine demo اختبار")) {
            LinearLayout box = section("اختبار Pine (Hook دوال Java/ART داخل هذا التطبيق)");
            box.addView(text(
                    "Pine يربط دوال Java/ART داخل عملية التطبيق نفسه فقط. "
                            + "هذا الاختبار يثبت أن المكتبة تعمل: target(41) يعيد 42 أصلاً، "
                            + "ومع تفعيل الهوك يعيد 999.",
                    12.5f, 0xFF8FA3D9, false));
            box.addView(switchCard("تفعيل Hook تجريبي على HookDemo.target",
                    HookEngine.isDemoHookEnabled(), v -> {
                        HookEngine.setDemoHookEnabled(v);
                        log.add("Pine demo hook " + (v ? "on" : "off"));
                    }));
            box.addView(fullButton("تشغيل الاختبار", v -> {
                hookOutput = HookEngine.runDemoTest();
                rebuildContent();
            }));
            content.addView(box);
        }

        if (matches("lsposed libxposed xposed hook لعبة game cross فحص inspect")) {
            LinearLayout box = section("Hook داخل لعبة — وحدة LSPosed / LibXposed API 102");
            box.addView(text(
                    "خطوات التشغيل:\n"
                            + "1) ثبّت LSPosed (Zygisk) على جهاز فيه Root.\n"
                            + "2) في مدير LSPosed فعّل وحدة Orbit Mod Menu.\n"
                            + "3) اختر لعبة/تطبيق الهدف ضمن النطاق (Scope).\n"
                            + "4) أوقف اللعبة تماماً ثم أعد تشغيلها.\n"
                            + "5) اضغط «اختبار اتصال الوحدة (Ping)» — يجب أن تظهر النتيجة أعلى القسم.\n"
                            + "ملاحظة: وحدة LSPosed تربط دوال Java/Kotlin فقط. لألعاب Unity IL2CPP "
                            + "استخدم قسم «Hook أصلي C++ / ShadowHook» بالأسفل لاعتراض دوال libil2cpp.so.",
                    13f, 0xFFD6DEFF, false));
            box.addView(fullButton("فتح مدير LSPosed", v -> launchLsposedManager()));

            box.addView(text("حزمة اللعبة (Package)", 12.5f, 0xFF8FA3D9, false));
            EditText pkg = editBox(hookPkg, "com.example.game", InputType.TYPE_CLASS_TEXT, s -> hookPkg = s);
            addWide(box, pkg);
            box.addView(fullButton("تشغيل الحزمة", v -> launchPackage(hookPkg)));

            box.addView(text("اسم الكلاس الكامل (Class)", 12.5f, 0xFF8FA3D9, false));
            EditText cls = editBox(hookClass, "com.example.game.Player",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> hookClass = s);
            addWide(box, cls);
            box.addView(fullButton("فحص الكلاس (عرض الحقول والدوال)",
                    v -> sendXposedCommand("inspect")));

            box.addView(text("اسم الدالة (Method)", 12.5f, 0xFF8FA3D9, false));
            EditText mth = editBox(hookMethod, "getGold",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> hookMethod = s);
            addWide(box, mth);

            box.addView(text("أنواع المعاملات (Params) — افصل بفاصلة أو اتركها فارغة",
                    12.5f, 0xFF8FA3D9, false));
            EditText par = editBox(hookParams, "int,java.lang.String",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> hookParams = s);
            addWide(box, par);

            Button modeBtn = smallButton("نمط الهوك: " + HOOK_MODE_NAMES[hookMode], v -> {
                hookMode = (hookMode + 1) % HOOK_MODE_NAMES.length;
                prefs.put("hookMode", String.valueOf(hookMode));
                rebuildContent();
            });
            addWide(box, modeBtn);

            if (hookMode == 2) {
                box.addView(text("رقم المعامل المراد تعديله (يبدأ من 0)",
                        12.5f, 0xFF8FA3D9, false));
                EditText ai = editBox(hookArgIndex, "0", InputType.TYPE_CLASS_NUMBER,
                        s -> hookArgIndex = s);
                addWide(box, ai);
            }

            String valueLabel;
            if (hookMode == 0) valueLabel = "القيمة المُرجعة (Const)";
            else if (hookMode == 2) valueLabel = "القيمة الجديدة للمعامل (Arg)";
            else valueLabel = "القيمة (غير مستخدمة في نمط Log)";
            box.addView(text(valueLabel, 12.5f, 0xFF8FA3D9, false));
            EditText val = editBox(hookValue, "999 أو true أو نص",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> hookValue = s);
            addWide(box, val);

            box.addView(fullButton("إرسال Hook إلى اللعبة", v -> sendXposedCommand("hook")));
            box.addView(fullButton("اختبار اتصال الوحدة (Ping)", v -> sendXposedCommand("ping")));
            content.addView(box);
        }

        if (matches("native shadowhook il2cpp c++ أصلي")) {
            LinearLayout box = section("Hook أصلي C++ — ShadowHook لألعاب Unity IL2CPP");
            box.addView(text(
                    "طبقة C++ أصلية (liborbitnative.so، arm64-v8a) تعمل داخل عملية اللعبة عبر وحدة LSPosed. "
                            + "تستطيع ربط دوال IL2CPP (كلاس + دالة) أو أي رمز مُصدَّر (Symbol) في مكتبة أصلية. "
                            + "تتطلب تفعيل وحدة Orbit Mod Menu في LSPosed واختيار اللعبة في Scope وإعادة تشغيلها. "
                            + "أنماط Arg/Log تدعم حتى 8 معاملات Integer و8 Floating، وConst يدعم أي عدد معاملات.",
                    13f, 0xFFD6DEFF, false));
            box.addView(fullButton("حالة الطبقة الأصلية (Native Status)",
                    v -> sendNativeCommand("native_status")));

            box.addView(text("قسم IL2CPP — كلاس كامل (Namespace.Class)",
                    12.5f, 0xFF8FA3D9, false));
            EditText ncls = editBox(nativeClass, "Game.Player",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> nativeClass = s);
            addWide(box, ncls);
            box.addView(fullButton("فحص كلاس IL2CPP (عرض الدوال والأنواع)",
                    v -> sendNativeCommand("native_inspect")));

            box.addView(text("اسم الدالة (Method)", 12.5f, 0xFF8FA3D9, false));
            EditText nmth = editBox(nativeMethod, "get_Gold",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> nativeMethod = s);
            addWide(box, nmth);

            box.addView(text("عدد معاملات الدالة — اتركه -1 لأي عدد",
                    12.5f, 0xFF8FA3D9, false));
            EditText nac = editBox(nativeArgCount, "-1",
                    InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED,
                    s -> nativeArgCount = s);
            addWide(box, nac);

            Button nmode = smallButton("نمط الهوك الأصلي: " + HOOK_MODE_NAMES[nativeMode], v -> {
                nativeMode = (nativeMode + 1) % HOOK_MODE_NAMES.length;
                prefs.put("nativeMode", String.valueOf(nativeMode));
                rebuildContent();
            });
            addWide(box, nmode);

            if (nativeMode == 2) {
                box.addView(text("رقم المعامل المعدّل — IL2CPP: ترتيب المعامل من 0، "
                                + "Symbol: رقم السجل (0-7)",
                        12.5f, 0xFF8FA3D9, false));
                EditText nai = editBox(nativeArgIndex, "0", InputType.TYPE_CLASS_NUMBER,
                        s -> nativeArgIndex = s);
                addWide(box, nai);
            }

            String nvalueLabel;
            if (nativeMode == 0) nvalueLabel = "القيمة المُرجعة الثابتة (Const)";
            else if (nativeMode == 2) nvalueLabel = "القيمة الجديدة للمعامل (Arg)";
            else nvalueLabel = "القيمة (غير مستخدمة في نمط Log)";
            box.addView(text(nvalueLabel, 12.5f, 0xFF8FA3D9, false));
            EditText nval = editBox(nativeValue, "99999 أو 1.5 أو true",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> nativeValue = s);
            addWide(box, nval);

            box.addView(fullButton("إرسال Hook IL2CPP (Unity)",
                    v -> sendNativeCommand("native_il2cpp")));

            box.addView(text("قسم Symbol — مكتبة ورمز أصلي مُصدَّر (اختصاصي)",
                    12.5f, 0xFF8FA3D9, false));
            EditText nlib = editBox(nativeLib, "libil2cpp.so",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> nativeLib = s);
            addWide(box, nlib);
            EditText nsym = editBox(nativeSymbol, "il2cpp_domain_get",
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                    s -> nativeSymbol = s);
            addWide(box, nsym);

            Button nret = smallButton("نوع إرجاع Symbol: " + NATIVE_RET_NAMES[nativeRetType], v -> {
                nativeRetType = (nativeRetType + 1) % NATIVE_RET_NAMES.length;
                prefs.put("nativeRetType", String.valueOf(nativeRetType));
                rebuildContent();
            });
            addWide(box, nret);
            Button nargt = smallButton("نوع معامل Arg لـ Symbol: " + NATIVE_ARG_NAMES[nativeArgType], v -> {
                nativeArgType = (nativeArgType + 1) % NATIVE_ARG_NAMES.length;
                prefs.put("nativeArgType", String.valueOf(nativeArgType));
                rebuildContent();
            });
            addWide(box, nargt);

            box.addView(fullButton("إرسال Hook رمز (Symbol)",
                    v -> sendNativeCommand("native_symbol")));
            box.addView(fullButton("إزالة كل Hooks الأصلية",
                    v -> sendNativeCommand("native_clear")));
            content.addView(box);
        }

        if (matches("shadowhook native inline")) {
            content.addView(card(text(
                    "ShadowHook 1.1.1 مضمّن في التطبيق (libshadowhook.so لـ arm64-v8a وarmeabi-v7a) "
                            + "ويستخدمه قسم «Hook أصلي C++» داخل عملية اللعبة عبر liborbitnative.so. "
                            + "إذا لم تكن اللعبة Unity أو تحتاج ربط رمز أجنبي استخدم قسم Symbol.",
                    12.5f, 0xFF8FA3D9, false)));
        }

        if (hookOutput != null && !hookOutput.isEmpty()) {
            content.addView(card(text(hookOutput, 13f, 0xFFD6DEFF, false)));
        }
    }

    private void sendXposedCommand(String type) {
        String pkg = hookPkg == null ? "" : hookPkg.trim();
        if (pkg.isEmpty()) {
            hookOutput = "أدخل اسم حزمة اللعبة (Package) أولاً.";
            rebuildContent();
            return;
        }
        Intent i = new Intent(ACTION_XPOSED_CONFIG);
        i.setPackage(pkg);
        i.putExtra("type", type);
        if ("inspect".equals(type)) {
            if (hookClass == null || hookClass.trim().isEmpty()) {
                hookOutput = "اسم الكلاس مطلوب للفحص.";
                rebuildContent();
                return;
            }
            i.putExtra("className", hookClass.trim());
        } else if ("hook".equals(type)) {
            if (hookClass == null || hookClass.trim().isEmpty()
                    || hookMethod == null || hookMethod.trim().isEmpty()) {
                hookOutput = "اسم الكلاس والدالة مطلوبان.";
                rebuildContent();
                return;
            }
            String mode = hookMode == 0 ? "const" : (hookMode == 1 ? "log" : "arg");
            String ai = hookArgIndex == null ? "0" : hookArgIndex.trim();
            if ("arg".equals(mode)) {
                if (ai.isEmpty()) ai = "0";
                try {
                    int idx = Integer.parseInt(ai);
                    if (idx < 0) throw new NumberFormatException();
                } catch (NumberFormatException e) {
                    hookOutput = "رقم المعامل غير صالح: " + ai;
                    rebuildContent();
                    return;
                }
                if (hookValue == null || hookValue.trim().isEmpty()) {
                    hookOutput = "أدخل القيمة الجديدة للمعامل.";
                    rebuildContent();
                    return;
                }
            }
            i.putExtra("className", hookClass.trim());
            i.putExtra("methodName", hookMethod.trim());
            i.putExtra("params", hookParams == null ? "" : hookParams.trim());
            i.putExtra("mode", mode);
            i.putExtra("argIndex", ai);
            i.putExtra("value", hookValue == null ? "" : hookValue);
        }
        prefs.put("hookPkg", pkg);
        prefs.put("hookClass", hookClass == null ? "" : hookClass);
        prefs.put("hookMethod", hookMethod == null ? "" : hookMethod);
        prefs.put("hookParams", hookParams == null ? "" : hookParams);
        prefs.put("hookValue", hookValue == null ? "" : hookValue);
        prefs.put("hookArgIndex", hookArgIndex == null ? "0" : hookArgIndex);
        prefs.put("hookMode", String.valueOf(hookMode));
        try {
            sendBroadcast(i);
            String what = "inspect".equals(type) ? "فحص الكلاس" : ("أمر " + type);
            hookOutput = "تم إرسال " + what + " إلى " + pkg
                    + "\nالنتيجة تظهر في بطاقة «آخر نتيجة من وحدة LSPosed» أعلى القسم.\n"
                    + "إذا لم تصل نتيجة: فعّل الوحدة في LSPosed واختر الحزمة في Scope وأعد تشغيل اللعبة.";
            log.add("Xposed cmd " + type + " -> " + pkg);
        } catch (Throwable t) {
            hookOutput = "فشل الإرسال: " + HookEngine.simpleError(t);
        }
        rebuildContent();
    }

    private void sendNativeCommand(String type) {
        String pkg = hookPkg == null ? "" : hookPkg.trim();
        prefs.put("nativeClass", nativeClass == null ? "" : nativeClass);
        prefs.put("nativeMethod", nativeMethod == null ? "" : nativeMethod);
        prefs.put("nativeArgCount", nativeArgCount == null ? "-1" : nativeArgCount);
        prefs.put("nativeArgIndex", nativeArgIndex == null ? "0" : nativeArgIndex);
        prefs.put("nativeValue", nativeValue == null ? "" : nativeValue);
        prefs.put("nativeLib", nativeLib == null ? "" : nativeLib);
        prefs.put("nativeSymbol", nativeSymbol == null ? "" : nativeSymbol);
        prefs.put("nativeMode", String.valueOf(nativeMode));
        prefs.put("nativeRetType", String.valueOf(nativeRetType));
        prefs.put("nativeArgType", String.valueOf(nativeArgType));
        if (pkg.isEmpty()) {
            hookOutput = "أدخل اسم حزمة اللعبة (Package) أولاً.";
            rebuildContent();
            return;
        }
        Intent i = new Intent(ACTION_XPOSED_CONFIG);
        i.setPackage(pkg);
        i.putExtra("type", type);
        String mode = nativeMode == 0 ? "const" : (nativeMode == 1 ? "log" : "arg");
        String ai = nativeArgIndex == null ? "0" : nativeArgIndex.trim();
        if (ai.isEmpty()) ai = "0";
        String val = nativeValue == null ? "" : nativeValue;
        String label;
        if ("native_status".equals(type)) {
            label = "حالة الطبقة الأصلية";
        } else if ("native_clear".equals(type)) {
            label = "إزالة كل Hooks الأصلية";
        } else if ("native_inspect".equals(type)) {
            if (nativeClass == null || nativeClass.trim().isEmpty()) {
                hookOutput = "اسم كلاس IL2CPP مطلوب للفحص.";
                rebuildContent();
                return;
            }
            i.putExtra("className", nativeClass.trim());
            label = "فحص كلاس IL2CPP";
        } else if ("native_il2cpp".equals(type)) {
            if (nativeClass == null || nativeClass.trim().isEmpty()
                    || nativeMethod == null || nativeMethod.trim().isEmpty()) {
                hookOutput = "اسم كلاس ودالة IL2CPP مطلوبان.";
                rebuildContent();
                return;
            }
            String ac = nativeArgCount == null ? "-1" : nativeArgCount.trim();
            if (ac.isEmpty()) ac = "-1";
            try {
                int n = Integer.parseInt(ac);
                if (n < -1) throw new NumberFormatException();
            } catch (NumberFormatException e) {
                hookOutput = "عدد المعاملات غير صالح: " + ac;
                rebuildContent();
                return;
            }
            if ("arg".equals(mode)) {
                try {
                    int idx = Integer.parseInt(ai);
                    if (idx < 0) throw new NumberFormatException();
                } catch (NumberFormatException e) {
                    hookOutput = "رقم المعامل غير صالح: " + ai;
                    rebuildContent();
                    return;
                }
                if (val.trim().isEmpty()) {
                    hookOutput = "أدخل القيمة الجديدة للمعامل.";
                    rebuildContent();
                    return;
                }
            }
            i.putExtra("className", nativeClass.trim());
            i.putExtra("methodName", nativeMethod.trim());
            i.putExtra("argCount", ac);
            i.putExtra("mode", mode);
            i.putExtra("argIndex", ai);
            i.putExtra("value", val);
            label = "Hook IL2CPP";
        } else if ("native_symbol".equals(type)) {
            if (nativeSymbol == null || nativeSymbol.trim().isEmpty()) {
                hookOutput = "اسم الرمز (Symbol) مطلوب.";
                rebuildContent();
                return;
            }
            if ("arg".equals(mode)) {
                try {
                    int idx = Integer.parseInt(ai);
                    if (idx < 0 || idx > 7) throw new NumberFormatException();
                } catch (NumberFormatException e) {
                    hookOutput = "سجل المعامل لـ Symbol يجب أن يكون بين 0 و 7: " + ai;
                    rebuildContent();
                    return;
                }
                if (val.trim().isEmpty()) {
                    hookOutput = "أدخل القيمة الجديدة للمعامل.";
                    rebuildContent();
                    return;
                }
            }
            String lib = nativeLib == null || nativeLib.trim().isEmpty()
                    ? "libil2cpp.so" : nativeLib.trim();
            i.putExtra("libName", lib);
            i.putExtra("symbolName", nativeSymbol.trim());
            i.putExtra("mode", mode);
            i.putExtra("retType", NATIVE_RET_VALUES[nativeRetType]);
            i.putExtra("argType", NATIVE_ARG_VALUES[nativeArgType]);
            i.putExtra("argIndex", ai);
            i.putExtra("value", val);
            label = "Hook Symbol";
        } else {
            hookOutput = "نوع أمر Native غير معروف: " + type;
            rebuildContent();
            return;
        }
        try {
            sendBroadcast(i);
            hookOutput = "تم إرسال " + label + " إلى " + pkg
                    + "\nالنتيجة تظهر في بطاقة «آخر نتيجة من وحدة LSPosed» أعلى القسم.\n"
                    + "إذا لم تصل نتيجة: فعّل الوحدة في LSPosed واختر الحزمة في Scope وأعد تشغيل اللعبة.";
            log.add("Native cmd " + type + " -> " + pkg);
        } catch (Throwable t) {
            hookOutput = "فشل الإرسال: " + HookEngine.simpleError(t);
        }
        rebuildContent();
    }

    private void launchLsposedManager() {
        String[] pkgs = {
                "org.lsposed.manager",
                "io.github.lsposed.manager",
                "com.solohsu.android.edxp.manager"
        };
        for (String p : pkgs) {
            try {
                Intent launch = getPackageManager().getLaunchIntentForPackage(p);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(launch);
                    hookOutput = "تم فتح مدير LSPosed (" + p + ")";
                    log.add("Open LSPosed manager " + p);
                    rebuildContent();
                    return;
                }
            } catch (Throwable ignored) { }
        }
        hookOutput = "لم أجد تطبيق مدير LSPosed باسم معروف. افتحه يدوياً من قائمة التطبيقات.";
        rebuildContent();
    }

    private void launchPackage(String pkg) {
        String p = pkg == null ? "" : pkg.trim();
        if (p.isEmpty()) {
            hookOutput = "أدخل اسم الحزمة أولاً.";
            rebuildContent();
            return;
        }
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(p);
            if (launch == null) {
                hookOutput = "لا توجد واجهة تشغيل للحزمة: " + p;
            } else {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
                hookOutput = "تم إرسال طلب تشغيل " + p;
                log.add("Launch package " + p);
            }
        } catch (Throwable t) {
            hookOutput = "فشل التشغيل: " + HookEngine.simpleError(t);
        }
        rebuildContent();
    }

    // ---------- Process selection ----------

    private void buildProcess() {
        String target = targetPid > 0
                ? targetName + " (" + targetPid + ")"
                : "لم تُختر بعد";
        content.addView(card(text("الهدف الحالي: " + target + "\n" + rootStatusText,
                13.5f, 0xFFD6DEFF, false)));
        content.addView(fullButton("تحديث قائمة العمليات", v -> refreshProcessesAsync()));

        if (loadingProcesses) {
            content.addView(card(text("جاري جلب قائمة العمليات...", 13.5f, 0xFF00E5FF, true)));
            return;
        }
        if (!processError.isEmpty()) {
            content.addView(card(text(processError, 13f, 0xFFFFCC80, false)));
        }
        List<RootShell.Proc> list = processes;
        if (list.isEmpty()) {
            if (!rootOk && rootChecked) {
                content.addView(card(text("قائمة العمليات تحتاج Root (su).",
                        13.5f, 0xFFFFCC80, false)));
            } else {
                content.addView(card(text("اضغط تحديث لجلب العمليات.",
                        13.5f, 0xFF8FA3D9, false)));
            }
            return;
        }
        int shown = 0;
        for (final RootShell.Proc p : list) {
            if (p == null) continue;
            if (!matches((p.name + " " + p.pid).toLowerCase(Locale.US))) continue;
            if (shown >= 100) break;
            shown++;
            String label = (p.pid == targetPid ? "● " : "") + p.name + "  (" + p.pid + ")";
            Button b = smallButton(label, v -> selectTarget(p));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, u(42));
            bp.bottomMargin = u(4);
            b.setLayoutParams(bp);
            content.addView(b);
        }
        if (shown == 0) {
            content.addView(text("لا توجد عملية مطابقة للبحث.", 13f, 0xFF8FA3D9, false));
        } else if (list.size() > shown) {
            content.addView(text("تظهر أول " + shown + " عملية من " + list.size()
                    + ". استخدم البحث لتضييق القائمة.", 12f, 0xFF8FA3D9, false));
        }
    }

    private void refreshProcessesAsync() {
        if (loadingProcesses) return;
        loadingProcesses = true;
        processError = "";
        if (panelOpen && "Process".equals(tab)) rebuildContent();
        new Thread(() -> {
            List<RootShell.Proc> result = new ArrayList<>();
            String err = "";
            try {
                result = RootShell.listProcesses();
                if (result.isEmpty()) {
                    err = "لم تُرجع su قائمة عمليات. تحقق من صلاحية Root.";
                }
            } catch (Throwable t) {
                err = "فشل جلب العمليات: " + HookEngine.simpleError(t);
            }
            processes = result;
            processError = err;
            processesLoaded = true;
            loadingProcesses = false;
            log.add("Process list: " + result.size());
            handler.post(() -> {
                if (!destroyed && panelOpen && "Process".equals(tab)) rebuildContent();
            });
        }, "orbit-proc-list").start();
    }

    private void selectTarget(RootShell.Proc p) {
        if (p == null) return;
        targetPid = p.pid;
        targetName = p.name;
        memOutput = "";
        scanState = new ScanState(new ArrayList<>(), new ArrayList<>());
        synchronized (selected) { selected.clear(); }
        mapsList = new ArrayList<>();
        synchronized (freezes) {
            for (FreezeEntry f : freezes) f.active = false;
            freezes.clear();
        }
        if (RootShell.looksLikePackage(p.name)
                && (hookPkg == null || hookPkg.trim().isEmpty())) {
            hookPkg = p.name;
            prefs.put("hookPkg", hookPkg);
        }
        log.add("Target: " + p.name + " (" + p.pid + ")");
        rebuildContent();
    }

    // ---------- Monitor / Settings / Log / About ----------

    private void buildMonitor() {
        if (matches("display frames fps الإطارات")) {
            fpsView = text(prefs.showFps()
                    ? String.format(Locale.US, "إطارات العرض: %.0f fps", fps)
                    : "إطارات العرض: مخفي", 15f, Color.WHITE, true);
            content.addView(card(fpsView));
        }
        if (matches("battery temperature voltage البطارية")) {
            content.addView(card(text(batteryLine(), 14f, 0xFFD6DEFF, false)));
        }
        if (matches("memory ram storage الذاكرة")) {
            content.addView(card(text(memoryLine(), 14f, 0xFFD6DEFF, false)));
        }
        if (matches("device android model الجهاز")) {
            content.addView(card(text(deviceLine(), 14f, 0xFFD6DEFF, false)));
        }
        if (matches("refresh تحديث")) {
            content.addView(fullButton("تحديث الآن", v -> rebuildContent()));
        }
    }

    private void buildSettings() {
        if (matches("theme color الثيم")) {
            LinearLayout box = section("الثيم");
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < Prefs.THEMES.length; i++) {
                final int idx = i;
                Button b = smallButton(Prefs.THEMES[i], v -> {
                    prefs.theme(idx);
                    refreshButton();
                    applyPanelBackground();
                    log.add("Theme: " + Prefs.THEMES[idx]);
                    rebuildContent();
                });
                b.setLayoutParams(new LinearLayout.LayoutParams(0, u(40), 1f));
                row.addView(b);
            }
            box.addView(row);
            box.addView(text("الحالي: " + Prefs.THEMES[prefs.theme()],
                    13f, 0xFFB9C6FF, false));
            content.addView(box);
        }
        if (matches("opacity transparency الشفافية")) {
            content.addView(sliderCard("الشفافية", prefs.opacity(), 0.4f, 1f, v -> {
                prefs.opacity(v);
                refreshButton();
                applyPanelBackground();
            }));
        }
        if (matches("button size حجم الزر")) {
            content.addView(sliderCard("حجم الزر العائم", prefs.buttonDp(), 44f, 84f, v -> {
                prefs.buttonDp(Math.round(v));
                refreshButton();
            }));
        }
        if (matches("panel scale مقياس القائمة")) {
            content.addView(sliderCard("مقياس القائمة", prefs.scale(), 0.8f, 1.25f, v -> {
                prefs.scale(v);
                applyPanelGeometry();
            }, () -> {
                applyPanelGeometry();
                rebuildContent();
            }));
        }
        if (matches("show fps counter عداد")) {
            content.addView(switchCard("إظهار عداد FPS", prefs.showFps(), v -> {
                prefs.showFps(v);
                log.add("FPS counter " + (v ? "on" : "off"));
                syncFps();
                handler.post(() -> { if (!destroyed && panelOpen) rebuildContent(); });
            }));
        }
        if (matches("show battery البطارية")) {
            content.addView(switchCard("إظهار سطر البطارية", prefs.showBattery(), v -> {
                prefs.showBattery(v);
                log.add("Battery line " + (v ? "on" : "off"));
            }));
        }
        if (matches("snap button edge الحافة")) {
            content.addView(switchCard("التصاق الزر بحافة الشاشة", prefs.snapEdge(), v -> {
                prefs.snapEdge(v);
                log.add("Snap to edge " + (v ? "on" : "off"));
            }));
        }
        if (matches("stop close exit إيقاف")) {
            content.addView(fullButton("إيقاف Orbit Mod Menu", v -> stopSelf()));
        }
    }

    private void buildLog() {
        List<String> lines = log.lines();
        if (lines.isEmpty()) {
            content.addView(text("لا توجد أحداث بعد.", 14f, 0xFFB9C6FF, false));
        } else {
            StringBuilder sb = new StringBuilder();
            for (String l : lines) sb.append(l).append('\n');
            content.addView(card(text(sb.toString().trim(), 12.5f, 0xFFD6DEFF, false)));
        }
        if (matches("clear log مسح السجل")) {
            content.addView(fullButton("مسح السجل", v -> {
                log.clear();
                rebuildContent();
            }));
        }
    }

    private void buildAbout() {
        content.addView(card(text(
                "Orbit Mod Menu 1.3.0\n\n"
                        + "قائمة مود عائمة لأندرويد:\n"
                        + "• Memory Patch عبر Root: قراءة وتفسير / كتابة / بحث / تصفية متعددة المراحل / تعديل جماعي / تجميد دوري / سحب Dump / خرائط الذاكرة.\n"
                        + "• أنواع القيم: HEX و DWORD و QWORD و FLOAT و DOUBLE مع نسخ ولصق من الحافظة.\n"
                        + "• Hook دوال Java/ART عبر Pine داخل عملية التطبيق.\n"
                        + "• طبقة C++ أصلية (liborbitnative.so) مبنية على ShadowHook داخل عملية اللعبة: ربط دوال IL2CPP وأي رمز أصلي بأنماط Const/Log/Arg وفحص كلاسات IL2CPP.\n"
                        + "• HiddenApiBypass 6.1 لتجاوز قيود الـ API المخفية.\n"
                        + "• وحدة LSPosed مبنية على LibXposed API 102: Ping، فحص الكلاس والدوال، Hook بإرجاع ثابت أو مراقبة أو تعديل معامل.\n"
                        + "• اختيار العمليات، مراقبة البطارية والذاكرة والجهاز، ثيمات وملفات تعريف وسجل محلي.\n\n"
                        + "الحدود الصريحة:\n"
                        + "لا يستطيع تطبيق عادي غير Root الحقن في لعبة أخرى؛ لذا Memory Patch يحتاج Root "
                        + "(Magisk/KernelSU/APatch)، والهوك الأصلي/Java داخل اللعبة يحتاج LSPosed + اختيار "
                        + "اللعبة في النطاق + إعادة تشغيلها. الهوك الأصلي يدعم arm64-v8a فقط حالياً. "
                        + "لا توجد حماية مضادة للغش أو تجاوز حماية، ولا اتصال بالإنترنت. "
                        + "استخدم التطبيق على ألعابك وتطبيقاتك المصرح لك بتعديلها فقط.",
                13f, 0xFFD6DEFF, false)));
    }

    // ---------- Live data ----------

    private String batteryLine() {
        if (!prefs.showBattery()) return "البطارية: مخفية (فعّلها من الإعدادات)";
        Intent i = registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i == null) return "البطارية: غير متاحة";
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
        int volt = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        String pct = (level >= 0 && scale > 0)
                ? Math.round(level * 100f / scale) + "%" : "?";
        String state = status == BatteryManager.BATTERY_STATUS_CHARGING ? "يشحن"
                : status == BatteryManager.BATTERY_STATUS_FULL ? "ممتلئة" : "تفريغ";
        return String.format(Locale.US, "البطارية: %s (%s)\nالحرارة: %.1f C\nالجهد: %.2f V",
                pct, state, temp / 10f, volt / 1000f);
    }

    private String deviceLine() {
        return "الجهاز: " + Build.MANUFACTURER + " " + Build.MODEL
                + "\nأندرويد: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + "\nCPU ABI: " + Build.SUPPORTED_ABIS[0];
    }

    private String memoryLine() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(mi);
        StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
        long freeGb = fs.getAvailableBytes() / (1024L * 1024L * 1024L);
        long totalGb = fs.getTotalBytes() / (1024L * 1024L * 1024L);
        return String.format(Locale.US,
                "RAM متاح: %.1f GB من %.1f GB\nالتخزين متاح: %d GB من %d GB",
                mi.availMem / 1e9, mi.totalMem / 1e9, freeGb, totalGb);
    }

    // ---------- Small view helpers ----------

    private interface FloatAction { void run(float v); }
    private interface BoolAction { void run(boolean v); }
    private interface TextAction { void run(String s); }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp * prefs.scale());
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(u(4), u(4), u(4), u(4));
        return t;
    }

    private LinearLayout card(View inner) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF141C3A);
        bg.setCornerRadius(u(14));
        bg.setStroke(u(1), 0xFF2A3A7A);
        box.setBackground(bg);
        int p = u(10);
        box.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = u(8);
        box.setLayoutParams(lp);
        box.addView(inner);
        return box;
    }

    private LinearLayout section(String title) {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        Button head = smallButton(title + "  v", null);
        head.setOnClickListener(v -> {
            boolean show = body.getVisibility() != View.VISIBLE;
            body.setVisibility(show ? View.VISIBLE : View.GONE);
            head.setText(title + (show ? "  v" : "  >"));
        });
        outer.addView(head);
        outer.addView(body);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = u(8);
        outer.setLayoutParams(lp);
        outer.setTag(body);
        return new SectionLayout(this, outer, body);
    }

    /** Layout whose addView routes children into the collapsible body. */
    private static final class SectionLayout extends LinearLayout {
        private final LinearLayout body;
        private boolean ready;

        SectionLayout(Context c, LinearLayout outer, LinearLayout body) {
            super(c);
            this.body = body;
            setOrientation(VERTICAL);
            ready = true;
            super.addView(outer);
        }

        @Override
        public void addView(View child) {
            if (ready && body != null) body.addView(child);
            else super.addView(child);
        }

        @Override
        public void addView(View child, ViewGroup.LayoutParams params) {
            if (ready && body != null) body.addView(child, params);
            else super.addView(child, params);
        }
    }

    private void addWide(LinearLayout parent, View child) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = u(6);
        parent.addView(child, lp);
    }

    private Button smallButton(String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTextSize(12.5f * prefs.scale());
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF1B2A5E, 0xFF2A1B5E});
        bg.setCornerRadius(u(10));
        bg.setStroke(u(1), prefs.accent());
        b.setBackground(bg);
        b.setPadding(u(8), u(4), u(8), u(4));
        if (click != null) {
            b.setOnClickListener(v -> {
                clearEditFocus();
                click.onClick(v);
            });
        }
        return b;
    }

    private Button fullButton(String label, View.OnClickListener click) {
        Button b = smallButton(label, click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, u(42));
        lp.bottomMargin = u(6);
        b.setLayoutParams(lp);
        return b;
    }

    private void makePanelFocusable() {
        if (panel == null || panelParams == null) return;
        if ((panelParams.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0) {
            panelParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            safeUpdate(panel, panelParams);
        }
    }

    private void showKeyboard(View target) {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT);
        } catch (Throwable ignored) { }
    }

    private void clearEditFocus() {
        if (panel == null) return;
        View focused = panel.findFocus();
        if (focused != null) focused.clearFocus();
        updatePanelFocusability();
    }

    private EditText editBox(String value, String hint, int inputType, TextAction action) {
        EditText e = new EditText(this);
        e.setText(value == null ? "" : value);
        e.setHint(hint);
        e.setHintTextColor(0xFF8FA3D9);
        e.setTextColor(Color.WHITE);
        e.setTextSize(13.5f * prefs.scale());
        e.setSingleLine(true);
        e.setInputType(inputType);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF141C3A);
        bg.setCornerRadius(u(10));
        bg.setStroke(u(1), 0xFF2A3A7A);
        e.setBackground(bg);
        e.setPadding(u(10), u(8), u(10), u(8));
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                action.run(s == null ? "" : s.toString());
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        e.setOnFocusChangeListener((v, hasFocus) -> handler.post(this::updatePanelFocusability));
        e.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                makePanelFocusable();
                handler.postDelayed(() -> {
                    if (destroyed || panel == null || !e.isAttachedToWindow()) return;
                    e.requestFocus();
                    showKeyboard(e);
                }, 60);
            }
            return false;
        });
        return e;
    }

    private LinearLayout sliderCard(String label, float value, float lo, float hi,
                                    FloatAction action) {
        return sliderCard(label, value, lo, hi, action, null);
    }

    private LinearLayout sliderCard(String label, float value, float lo, float hi,
                                    FloatAction action, Runnable onDone) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final TextView head = text(
                String.format(Locale.US, "%s: %.2f", label, value),
                14f, Color.WHITE, true);
        box.addView(head);
        SeekBar bar = new SeekBar(this);
        bar.setMax(100);
        bar.setProgress(Math.round((value - lo) / (hi - lo) * 100f));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (!fromUser) return;
                float v = lo + (hi - lo) * p / 100f;
                head.setText(String.format(Locale.US, "%s: %.2f", label, v));
                action.run(v);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                if (onDone != null) onDone.run();
            }
        });
        box.addView(bar);
        return card(box);
    }

    private LinearLayout switchCard(String label, boolean value, BoolAction action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = text(label, 13.5f, Color.WHITE, false);
        t.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(t);
        Switch sw = new Switch(this);
        sw.setChecked(value);
        sw.setOnCheckedChangeListener((v, checked) -> action.run(checked));
        row.addView(sw);
        return card(row);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private int u(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density * prefs.scale());
    }
}
