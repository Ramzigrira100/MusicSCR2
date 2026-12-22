package com.orbit.menu.xposed;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * JNI bridge to liborbitnative.so (arm64-v8a). The library is loaded inside
 * the target game process by the LSPosed module and links against the
 * ShadowHook native library bundled in the same APK.
 */
final class NativeBridge {
    private static final Object LOCK = new Object();
    private static boolean loadTried;
    private static boolean loadOk;
    private static String loadError = "الطبقة الأصلية غير محمّلة";

    private NativeBridge() { }

    static boolean ensureLoaded(Context ctx, ApplicationInfo moduleInfo) {
        synchronized (LOCK) {
            if (loadTried) return loadOk;
            loadTried = true;
            Throwable last = null;
            try {
                System.loadLibrary("orbitnative");
                loadOk = true;
                return true;
            } catch (Throwable t) {
                last = t;
            }
            if (moduleInfo != null && moduleInfo.nativeLibraryDir != null) {
                try {
                    File sh = new File(moduleInfo.nativeLibraryDir, "libshadowhook.so");
                    if (sh.exists()) {
                        try {
                            System.load(sh.getAbsolutePath());
                        } catch (Throwable ignored) { }
                    }
                    File on = new File(moduleInfo.nativeLibraryDir, "liborbitnative.so");
                    if (on.exists()) {
                        System.load(on.getAbsolutePath());
                        loadOk = true;
                        return true;
                    }
                } catch (Throwable t) {
                    last = t;
                }
            }
            if (moduleInfo != null && moduleInfo.sourceDir != null && ctx != null) {
                try {
                    String abi = "arm64-v8a";
                    if (Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0) {
                        abi = Build.SUPPORTED_ABIS[0];
                    }
                    if (!"arm64-v8a".equals(abi)) {
                        throw new UnsatisfiedLinkError(
                                "native layer supports arm64-v8a only (device ABI: " + abi + ")");
                    }
                    File dir = new File(ctx.getCodeCacheDir(), "orbitnative");
                    if (!dir.exists() && !dir.mkdirs() && !dir.exists()) {
                        throw new java.io.IOException("cannot create " + dir);
                    }
                    File sh = new File(dir, "libshadowhook.so");
                    File on = new File(dir, "liborbitnative.so");
                    boolean gotSh = extract(moduleInfo.sourceDir,
                            "lib/" + abi + "/libshadowhook.so", sh);
                    boolean gotOn = extract(moduleInfo.sourceDir,
                            "lib/" + abi + "/liborbitnative.so", on);
                    if (gotOn) {
                        if (gotSh) {
                            try {
                                System.load(sh.getAbsolutePath());
                            } catch (Throwable ignored) { }
                        }
                        System.load(on.getAbsolutePath());
                        loadOk = true;
                        return true;
                    }
                } catch (Throwable t) {
                    last = t;
                }
            }
            loadError = last == null
                    ? "مكتبة liborbitnative.so غير موجودة (تتوفر لـ arm64-v8a)"
                    : (last.getClass().getSimpleName()
                        + (last.getMessage() == null ? "" : ": " + last.getMessage()));
            return false;
        }
    }

    static String loadError() {
        synchronized (LOCK) {
            return loadError;
        }
    }

    private static boolean extract(String apkPath, String entryName, File out)
            throws Exception {
        ZipFile zip = null;
        InputStream in = null;
        OutputStream os = null;
        try {
            zip = new ZipFile(apkPath);
            ZipEntry entry = zip.getEntry(entryName);
            if (entry == null) return false;
            if (out.exists() && out.length() == entry.getSize() && out.length() > 0) {
                return true;
            }
            File parent = out.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            in = zip.getInputStream(entry);
            os = new FileOutputStream(out);
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            os.flush();
            return out.length() > 0;
        } finally {
            if (os != null) try { os.close(); } catch (Throwable ignored) { }
            if (in != null) try { in.close(); } catch (Throwable ignored) { }
            if (zip != null) try { zip.close(); } catch (Throwable ignored) { }
        }
    }

    static native String nativeStatus();
    static native String hookIl2cpp(String className, String methodName, int argCount,
                                    String mode, String argIndex, String value);
    static native String hookSymbol(String lib, String symbol, String mode,
                                    String retType, String argType, String argIndex,
                                    String value);
    static native String inspectIl2cpp(String className);
    static native String pollLog();
    static native int unhookAll();
}
