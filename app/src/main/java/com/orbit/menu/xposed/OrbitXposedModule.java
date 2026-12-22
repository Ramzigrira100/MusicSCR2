package com.orbit.menu.xposed;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.util.Log;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;

/**
 * Entry point loaded by LSPosed inside the scoped game/app process using the
 * modern LibXposed API 102. It registers a broadcast receiver (through an
 * Application.onCreate hook) that accepts hook commands from the Orbit Mod
 * Menu floating panel:
 *
 *   action: com.orbit.menu.XPOSED_CONFIG
 *   type:   "ping" | "hook"
 *   hook:   className, methodName, params, mode ("const"|"log"), value
 */
public class OrbitXposedModule extends XposedModule {
    private static final String TAG = "OrbitXposed";
    private static final String ACTION_CONFIG = "com.orbit.menu.XPOSED_CONFIG";
    private static final String ACTION_RESULT = "com.orbit.menu.XPOSED_RESULT";
    private static final String MENU_PACKAGE = "com.orbit.menu";

    private Context appContext;
    private ClassLoader appClassLoader;
    private String packageName = "";
    private BroadcastReceiver receiver;
    private boolean receiverRegistered;
    private volatile boolean nativePollerStarted;
    private final Map<String, XposedInterface.HookHandle> hooks = new HashMap<>();

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        try {
            log(Log.INFO, TAG, "loaded in " + param.getProcessName());
            log(Log.INFO, TAG, "framework: " + getFrameworkName() + " ("
                    + getFrameworkVersion() + ") API " + getApiVersion());
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "onModuleLoaded failed", t);
        }
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        try {
            appClassLoader = param.getClassLoader();
            packageName = param.getPackageName();
            log(Log.INFO, TAG, "onPackageReady: " + packageName);
            Method onCreate = android.app.Application.class.getDeclaredMethod("onCreate");
            hook(onCreate).intercept(chain -> {
                Object result = chain.proceed();
                Object self = chain.getThisObject();
                if (self instanceof Context) setupReceiver((Context) self);
                return result;
            });
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "onPackageReady failed", t);
        }
    }

    private synchronized void setupReceiver(Context context) {
        if (receiverRegistered) return;
        try {
            Context app = context.getApplicationContext();
            appContext = app != null ? app : context;
            receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent intent) {
                    if (intent == null) return;
                    String type = intent.getStringExtra("type");
                    if (type == null || type.trim().isEmpty()) type = "ping";
                    try {
                        String result;
                        if ("ping".equals(type)) {
                            result = "الوحدة نشطة في " + packageName
                                    + " (API " + getApiVersion() + ")";
                        } else if ("hook".equals(type)) {
                            result = installHook(intent);
                        } else if ("inspect".equals(type)) {
                            result = inspectClass(intent);
                        } else if (type.startsWith("native_")) {
                            result = handleNative(intent, type);
                        } else {
                            result = "نوع أمر غير معروف: " + type;
                        }
                        sendResult(result);
                    } catch (Throwable t) {
                        log(Log.ERROR, TAG, "command failed", t);
                        sendResult("فشل: " + t.getClass().getSimpleName()
                                + (t.getMessage() == null ? "" : ": " + t.getMessage()));
                    }
                }
            };
            IntentFilter filter = new IntentFilter(ACTION_CONFIG);
            if (Build.VERSION.SDK_INT >= 33) {
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                appContext.registerReceiver(receiver, filter);
            }
            receiverRegistered = true;
            log(Log.INFO, TAG, "config receiver registered in " + packageName);
            sendResult("الوحدة جاهزة في " + packageName);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "registerReceiver failed", t);
        }
    }

    private String handleNative(Intent intent, String type) {
        if (appContext == null) return "الوحدة لم تجهز بعد";
        ApplicationInfo info = null;
        try {
            info = getModuleApplicationInfo();
        } catch (Throwable ignored) { }
        if (!NativeBridge.ensureLoaded(appContext, info)) {
            return "فشل تحميل الطبقة الأصلية: " + NativeBridge.loadError();
        }
        try {
            if ("native_status".equals(type)) {
                return NativeBridge.nativeStatus();
            }
            if ("native_inspect".equals(type)) {
                String className = trim(intent.getStringExtra("className"));
                if (className.isEmpty()) return "اسم الكلاس مطلوب للفحص";
                return stripNativePrefix(NativeBridge.inspectIl2cpp(className));
            }
            if ("native_il2cpp".equals(type)) {
                String className = trim(intent.getStringExtra("className"));
                String methodName = trim(intent.getStringExtra("methodName"));
                if (className.isEmpty() || methodName.isEmpty()) {
                    return "اسم الكلاس والدالة مطلوبان";
                }
                String mode = trim(intent.getStringExtra("mode"));
                if (mode.isEmpty()) mode = "const";
                int argCount = -1;
                String ac = trim(intent.getStringExtra("argCount"));
                if (!ac.isEmpty()) {
                    try {
                        argCount = Integer.parseInt(ac);
                    } catch (NumberFormatException e) {
                        return "عدد المعاملات غير صالح: " + ac;
                    }
                }
                String argIndex = trim(intent.getStringExtra("argIndex"));
                String value = intent.getStringExtra("value");
                String raw = NativeBridge.hookIl2cpp(className, methodName, argCount,
                        mode, argIndex, value == null ? "" : value);
                return finishNativeResult(raw);
            }
            if ("native_symbol".equals(type)) {
                String lib = trim(intent.getStringExtra("libName"));
                if (lib.isEmpty()) lib = "libil2cpp.so";
                String symbol = trim(intent.getStringExtra("symbolName"));
                if (symbol.isEmpty()) return "اسم الرمز (Symbol) مطلوب";
                String mode = trim(intent.getStringExtra("mode"));
                if (mode.isEmpty()) mode = "const";
                String retType = trim(intent.getStringExtra("retType"));
                if (retType.isEmpty()) retType = "int";
                String argType = trim(intent.getStringExtra("argType"));
                if (argType.isEmpty()) argType = "int";
                String argIndex = trim(intent.getStringExtra("argIndex"));
                String value = intent.getStringExtra("value");
                String raw = NativeBridge.hookSymbol(lib, symbol, mode, retType,
                        argType, argIndex, value == null ? "" : value);
                return finishNativeResult(raw);
            }
            if ("native_clear".equals(type)) {
                int n = NativeBridge.unhookAll();
                return "تم إزالة " + n + " Hook أصلي";
            }
            return "نوع أمر Native غير معروف: " + type;
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "native command failed", t);
            return "فشل أمر Native: " + t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : ": " + t.getMessage());
        }
    }

    private String finishNativeResult(String raw) {
        if (raw == null) return "لا توجد نتيجة من الطبقة الأصلية";
        if (raw.startsWith("OK|")) {
            startNativePoller();
            return raw.substring(3);
        }
        if (raw.startsWith("ERR|")) return raw.substring(4);
        return raw;
    }

    private static String stripNativePrefix(String raw) {
        if (raw == null) return "لا توجد نتيجة من الطبقة الأصلية";
        if (raw.startsWith("OK|")) return raw.substring(3);
        if (raw.startsWith("ERR|")) return raw.substring(4);
        return raw;
    }

    private void startNativePoller() {
        if (nativePollerStarted) return;
        synchronized (this) {
            if (nativePollerStarted) return;
            nativePollerStarted = true;
            Thread t = new Thread(() -> {
                while (true) {
                    try {
                        String line;
                        int n = 0;
                        while (n < 12 && (line = NativeBridge.pollLog()) != null) {
                            sendResult("Native: " + line);
                            n++;
                        }
                        Thread.sleep(400L);
                    } catch (InterruptedException e) {
                        break;
                    } catch (Throwable ignored) {
                        try {
                            Thread.sleep(1000L);
                        } catch (InterruptedException e) {
                            break;
                        }
                    }
                }
            }, "orbit-native-log");
            t.setDaemon(true);
            t.start();
        }
    }

    private String installHook(Intent intent) throws Throwable {
        String className = trim(intent.getStringExtra("className"));
        String methodName = trim(intent.getStringExtra("methodName"));
        String params = trim(intent.getStringExtra("params"));
        String mode = trim(intent.getStringExtra("mode"));
        String value = intent.getStringExtra("value");
        String argIndexRaw = trim(intent.getStringExtra("argIndex"));
        if (className.isEmpty() || methodName.isEmpty()) {
            throw new IllegalArgumentException("اسم الكلاس والدالة مطلوبان");
        }
        if (mode.isEmpty()) mode = "const";
        if (!"const".equals(mode) && !"log".equals(mode) && !"arg".equals(mode)) {
            throw new IllegalArgumentException("نمط هوك غير معروف: " + mode);
        }

        Class<?> cls = Class.forName(className, false, appClassLoader);
        Class<?>[] pts = parseParams(params, appClassLoader);
        Method method = findMethod(cls, methodName, pts);

        final boolean constMode = "const".equals(mode);
        final boolean argMode = "arg".equals(mode);
        final Class<?> returnType = method.getReturnType();
        final Object constVal = constMode ? convertReturn(value, returnType) : null;
        int argIndex = 0;
        if (argIndexRaw.isEmpty()) {
            argIndex = 0;
        } else {
            try {
                argIndex = Integer.parseInt(argIndexRaw);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("رقم المعامل غير صالح: " + argIndexRaw);
            }
        }
        if (argMode) {
            Class<?>[] declared = method.getParameterTypes();
            if (argIndex < 0 || argIndex >= declared.length) {
                throw new IllegalArgumentException("رقم المعامل " + argIndex
                        + " خارج النطاق (عدد المعاملات " + declared.length + ")");
            }
        }
        final int finalArgIndex = argIndex;
        final Object argVal = argMode
                ? convertReturn(value, method.getParameterTypes()[finalArgIndex]) : null;
        final String label = className + "." + methodName;
        final String id = label + "(" + params + ")";

        XposedInterface.HookHandle old = hooks.remove(id);
        if (old != null) {
            try { old.unhook(); } catch (Throwable ignored) { }
        }
        final AtomicInteger calls = new AtomicInteger();
        XposedInterface.HookHandle handle = hook(method).intercept(chain -> {
            Object result;
            String detail;
            if (constMode) {
                result = returnType == void.class ? null : constVal;
                detail = label + " -> const " + String.valueOf(constVal);
            } else if (argMode) {
                Object[] newArgs = chain.getArgs().toArray();
                newArgs[finalArgIndex] = argVal;
                result = chain.proceed(newArgs);
                detail = label + " args[" + finalArgIndex + "]=" + String.valueOf(argVal)
                        + " -> " + String.valueOf(result);
            } else {
                result = chain.proceed();
                detail = label + "(" + String.valueOf(chain.getArgs())
                        + ") -> " + String.valueOf(result);
            }
            log(Log.INFO, TAG, "hook " + detail);
            if (calls.incrementAndGet() <= 20) sendResult("نداء: " + detail);
            return result;
        });
        hooks.put(id, handle);
        log(Log.INFO, TAG, "hook installed: " + id + " mode=" + mode);
        String modeDesc;
        if (constMode) {
            modeDesc = " (إرجاع ثابت: " + value + ")";
        } else if (argMode) {
            modeDesc = " (تعديل المعامل " + finalArgIndex + " إلى " + value + ")";
        } else {
            modeDesc = " (مراقبة/Log)";
        }
        return "تم تثبيت Hook على " + label + modeDesc;
    }

    private Method findMethod(Class<?> cls, String name, Class<?>[] pts)
            throws NoSuchMethodException {
        try {
            return cls.getDeclaredMethod(name, pts);
        } catch (NoSuchMethodException first) {
            List<Method> matches = new ArrayList<>();
            for (Method m : cls.getDeclaredMethods()) {
                if (m.getName().equals(name)) matches.add(m);
            }
            if (pts.length == 0 && matches.size() == 1) return matches.get(0);
            if (matches.isEmpty()) throw first;
            StringBuilder sb = new StringBuilder("توقيع الدالة غير مطابق. المتاح في ")
                    .append(cls.getName()).append(":\n");
            for (int i = 0; i < matches.size() && i < 12; i++) {
                sb.append("  ").append(methodSig(matches.get(i))).append("\n");
            }
            if (matches.size() > 12) sb.append("  ...\n");
            throw new NoSuchMethodException(sb.toString());
        }
    }

    private String inspectClass(Intent intent) throws Throwable {
        String className = trim(intent.getStringExtra("className"));
        if (className.isEmpty()) throw new IllegalArgumentException("اسم الكلاس مطلوب");
        Class<?> cls = Class.forName(className, false, appClassLoader);
        StringBuilder sb = new StringBuilder("فحص الكلاس ").append(className).append("\n");
        Class<?> sup = cls.getSuperclass();
        if (sup != null) sb.append("الأب: ").append(sup.getName()).append("\n");
        sb.append("الحقول:\n");
        int count = 0;
        for (Field f : cls.getDeclaredFields()) {
            if (count++ >= 40) { sb.append("  ...\n"); break; }
            sb.append("  ").append(Modifier.toString(f.getModifiers())).append(" ")
                    .append(f.getType().getSimpleName()).append(" ")
                    .append(f.getName()).append("\n");
            if (sb.length() > 6000) return sb.append("... (اقتصر العرض)\n").toString();
        }
        sb.append("البناة:\n");
        count = 0;
        for (Constructor<?> c : cls.getDeclaredConstructors()) {
            if (count++ >= 15) { sb.append("  ...\n"); break; }
            sb.append("  ").append(Modifier.toString(c.getModifiers())).append(" ")
                    .append(cls.getSimpleName()).append("(");
            Class<?>[] ps = c.getParameterTypes();
            for (int i = 0; i < ps.length; i++) {
                if (i > 0) sb.append(", ");
                sb.append(ps[i].getSimpleName());
            }
            sb.append(")\n");
            if (sb.length() > 6000) return sb.append("... (اقتصر العرض)\n").toString();
        }
        sb.append("الدوال:\n");
        count = 0;
        for (Method m : cls.getDeclaredMethods()) {
            if (count++ >= 80) { sb.append("  ...\n"); break; }
            sb.append("  ").append(methodSig(m)).append("\n");
            if (sb.length() > 6000) return sb.append("... (اقتصر العرض)\n").toString();
        }
        return sb.toString();
    }

    private static String methodSig(Method m) {
        StringBuilder sb = new StringBuilder();
        sb.append(Modifier.toString(m.getModifiers())).append(" ")
                .append(m.getReturnType().getSimpleName()).append(" ")
                .append(m.getName()).append("(");
        Class<?>[] ps = m.getParameterTypes();
        for (int i = 0; i < ps.length; i++) {
            if (i > 0) sb.append(", ");
            sb.append(ps[i].getSimpleName());
        }
        sb.append(")");
        return sb.toString();
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static Class<?>[] parseParams(String raw, ClassLoader cl) throws ClassNotFoundException {
        if (raw == null || raw.trim().isEmpty()) return new Class<?>[0];
        String[] parts = raw.split(",");
        List<Class<?>> out = new ArrayList<>();
        for (String p : parts) {
            String t = p.trim();
            if (t.isEmpty()) continue;
            out.add(resolveType(t, cl));
        }
        return out.toArray(new Class<?>[0]);
    }

    private static Class<?> resolveType(String name, ClassLoader cl) throws ClassNotFoundException {
        if (name.endsWith("[]")) {
            String baseName = name.substring(0, name.length() - 2).trim();
            Class<?> base = resolveType(baseName, cl);
            return Array.newInstance(base, new int[]{0}).getClass();
        }
        if ("boolean".equals(name)) return boolean.class;
        if ("byte".equals(name)) return byte.class;
        if ("short".equals(name)) return short.class;
        if ("int".equals(name)) return int.class;
        if ("long".equals(name)) return long.class;
        if ("float".equals(name)) return float.class;
        if ("double".equals(name)) return double.class;
        if ("char".equals(name)) return char.class;
        if ("void".equals(name)) return void.class;
        return Class.forName(name, false, cl);
    }

    private static long parseLongValue(String value) {
        if (value == null) throw new IllegalArgumentException("القيمة فارغة");
        String s = value.trim().toLowerCase(Locale.US);
        if (s.isEmpty()) throw new IllegalArgumentException("القيمة فارغة");
        try {
            if (s.startsWith("0x")) return Long.parseUnsignedLong(s.substring(2), 16);
            try {
                return Long.parseLong(s);
            } catch (NumberFormatException decFail) {
                return Long.parseUnsignedLong(s, 16);
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("قيمة رقمية غير صالحة: " + value);
        }
    }

    private static Object convertReturn(String value, Class<?> type) {
        if (type == void.class || type == Void.class) return null;
        if (type == String.class) return value == null ? "" : value;
        if (type == boolean.class || type == Boolean.class) {
            String s = value == null ? "" : value.trim().toLowerCase(Locale.US);
            return "true".equals(s) || "1".equals(s) || "yes".equals(s);
        }
        if (type == byte.class || type == Byte.class) return (byte) parseLongValue(value);
        if (type == short.class || type == Short.class) return (short) parseLongValue(value);
        if (type == int.class || type == Integer.class) return (int) parseLongValue(value);
        if (type == long.class || type == Long.class) return parseLongValue(value);
        if (type == float.class || type == Float.class) {
            return value == null ? 0f : Float.parseFloat(value.trim());
        }
        if (type == double.class || type == Double.class) {
            return value == null ? 0d : Double.parseDouble(value.trim());
        }
        if (type == char.class || type == Character.class) {
            return value == null || value.isEmpty() ? '\0' : value.charAt(0);
        }
        return value;
    }

    private void sendResult(String text) {
        if (appContext == null) return;
        try {
            Intent i = new Intent(ACTION_RESULT);
            i.setPackage(MENU_PACKAGE);
            i.putExtra("text", text);
            appContext.sendBroadcast(i);
        } catch (Throwable ignored) { }
    }
}
