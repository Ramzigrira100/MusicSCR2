package com.orbit.menu;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Orbit Mod Menu home screen. Requests the overlay permission and starts the
 * floating control panel. The floating menu contains root memory patch,
 * Pine/ShadowHook/HiddenApiBypass engine status, process selection and the
 * LSPosed hook command sender.
 */
public class MainActivity extends Activity {
    private Prefs prefs;
    private TextView status;
    private TextView envStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);

        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
        }

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(22);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(0xFF0A0E1E);
        scroll.addView(root);
        scroll.setBackgroundColor(0xFF0A0E1E);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars =
                        insets.getInsets(WindowInsets.Type.systemBars());
                top = bars.top;
                bottom = bars.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            root.setPadding(pad, pad + top, pad, pad + bottom);
            return insets;
        });
        setContentView(scroll);

        OrbitButtonView logo = new OrbitButtonView(this);
        logo.setColors(prefs.accent(), prefs.accent2());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(96), dp(96));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(10);
        root.addView(logo, lp);

        root.addView(title("Orbit Mod Menu", 32));
        root.addView(subtitle("قائمة مود (Mod Menu) عائمة لأندرويد مع أدوات Hook و Memory Patch."));

        status = subtitle("");
        status.setTextColor(0xFFB9C6FF);
        root.addView(status);

        envStatus = subtitle("");
        envStatus.setTextColor(0xFFB9C6FF);
        root.addView(envStatus);

        root.addView(actionButton("منح صلاحية الظهور فوق التطبيقات", v -> requestOverlay()));
        root.addView(actionButton("تشغيل القائمة العائمة", v -> startOverlay()));
        root.addView(actionButton("إيقاف القائمة العائمة", v -> {
            stopService(new Intent(this, OverlayService.class));
            new LogStore(this).add("Floating menu stopped from home screen");
            refresh();
        }));
        root.addView(actionButton("فحص Root", v -> checkEnvironment(true)));
        root.addView(actionButton("تهيئة محركات الهوك (Pine / ShadowHook / HiddenAPI)",
                v -> initHookEngines()));

        root.addView(subtitle("\nالمكونات المدمجة\n"
                + "• Pine 0.3.0: Hook دوال Java/ART داخل عملية التطبيق.\n"
                + "• ShadowHook 1.1.1: مكتبة Hook أصلية (inline) لمعماريات ARM.\n"
                + "• HiddenApiBypass 6.1: تجاوز قيود الـ API المخفية في أندرويد.\n"
                + "• LibXposed API 102: وحدة LSPosed حديثة تعمل داخل عملية اللعبة.\n\n"
                + "الحدود الصريحة\n"
                + "أندرويد يمنع أي تطبيق عادي غير Root من الحقن في لعبة أخرى. "
                + "لذا: Memory Patch لألعاب أخرى يحتاج Root (Magisk/KernelSU/APatch) "
                + "لقراءة وكتابة /proc/<pid>/mem؛ و Hook دوال Java داخل اللعبة يحتاج "
                + "LSPosed لتفعيل وحدة Orbit Mod Menu واختيار اللعبة في النطاق (Scope). "
                + "Pine و ShadowHook يعملان داخل عملية هذا التطبيق نفسه. "
                + "لا يحتوي التطبيق على تجاوز مضاد للغش ولا اتصال بالإنترنت؛ "
                + "استخدمه على ألعابك وتطبيقاتك المصرح لك بتعديلها."));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        checkEnvironment(false);
    }

    private void refresh() {
        boolean granted = Settings.canDrawOverlays(this);
        status.setText(granted
                ? "صلاحية الظهور فوق التطبيقات: ممنوحة. يمكنك تشغيل القائمة العائمة."
                : "صلاحية الظهور فوق التطبيقات: غير ممنوحة بعد.");
    }

    private void checkEnvironment(boolean force) {
        if (force) RootShell.resetCache();
        envStatus.setText("جاري فحص بيئة الجهاز...");
        new Thread(() -> {
            boolean root = RootShell.isRootAvailable();
            String info = "Root (su): " + (root ? "متاح" : "غير متاح")
                    + " — " + Build.MANUFACTURER + " " + Build.MODEL
                    + " · Android " + Build.VERSION.RELEASE
                    + " (API " + Build.VERSION.SDK_INT + ")"
                    + "\nCPU ABI: " + Build.SUPPORTED_ABIS[0];
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) envStatus.setText(info);
            });
        }, "orbit-env-check").start();
    }

    private void initHookEngines() {
        envStatus.setText("جاري تهيئة Pine / ShadowHook / HiddenApiBypass...");
        new Thread(() -> {
            HookEngine.init(getApplicationContext());
            String summary = HookEngine.summary();
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) envStatus.setText(summary);
            });
        }, "orbit-hook-init").start();
    }

    private void requestOverlay() {
        if (Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "الصلاحية ممنوحة بالفعل", Toast.LENGTH_SHORT).show();
            return;
        }
        prefs.askedOverlay(true);
        Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        try {
            startActivity(i);
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
        }
    }

    private void startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "امنح صلاحية الظهور فوق التطبيقات أولاً", Toast.LENGTH_LONG).show();
            if (!prefs.askedOverlay()) requestOverlay();
            return;
        }
        boolean askingNotifications = Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (askingNotifications) {
            requestPermissions(
                    new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
        Intent i = new Intent(this, OverlayService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
        new LogStore(this).add("Floating mod menu started");
        Toast.makeText(this, "Orbit Mod Menu يعمل الآن. اضغط الزر العائم لفتح القائمة.",
                Toast.LENGTH_LONG).show();
        if (!askingNotifications) moveTaskToBack(true);
    }

    private TextView title(String text, int sp) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(Color.WHITE);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private TextView subtitle(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(15);
        t.setTextColor(0xFFD6DEFF);
        t.setPadding(0, dp(8), 0, dp(8));
        return t;
    }

    private Button actionButton(String text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{prefs.accent(), prefs.accent2()});
        bg.setCornerRadius(dp(14));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
