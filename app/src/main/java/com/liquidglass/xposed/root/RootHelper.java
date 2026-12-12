package com.liquidglass.xposed.root;

import android.content.Context;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStreamReader;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class RootHelper {

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    public interface Callback {
        void onResult(boolean success, String message);
    }

    private RootHelper() {}

    public static void checkRootAsync(Callback callback) {
        EXECUTOR.execute(() -> {
            CommandResult result = runSuCommand("id");
            boolean ok = result.exitCode == 0 && result.output.contains("uid=0");
            callback.onResult(ok, ok ? result.output.trim() : result.error.trim());
        });
    }

    public static boolean isWindowBlurEnabled(Context context) {
        try {
            int disabled = Settings.Global.getInt(
                context.getContentResolver(),
                "disable_window_blurs",
                0
            );
            return disabled == 0;
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static void enableWindowBlurAsync(Callback callback) {
        EXECUTOR.execute(() -> {
            CommandResult result = runSuCommand(
                "settings put global disable_window_blurs 0 && setprop persist.sys.ui.hw true"
            );
            boolean ok = result.exitCode == 0;
            callback.onResult(ok, ok ? "Window blurs enabled" : result.error.trim());
        });
    }

    public static void restartSystemUIAsync(Callback callback) {
        EXECUTOR.execute(() -> {
            CommandResult result = runSuCommand(
                "pkill -f com.android.systemui || killall com.android.systemui"
            );
            boolean ok = result.exitCode == 0;
            callback.onResult(ok, ok ? "SystemUI restarted" : result.error.trim());
        });
    }

    private static CommandResult runSuCommand(String cmd) {
        Process process = null;
        try {
            process = Runtime.getRuntime().exec("su");
            DataOutputStream os = new DataOutputStream(process.getOutputStream());
            os.writeBytes(cmd + "\n");
            os.writeBytes("exit\n");
            os.flush();

            StringBuilder out = new StringBuilder();
            StringBuilder err = new StringBuilder();

            try (BufferedReader outReader = new BufferedReader(new InputStreamReader(process.getInputStream()));
                 BufferedReader errReader = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
                String line;
                while ((line = outReader.readLine()) != null) {
                    out.append(line).append('\n');
                }
                while ((line = errReader.readLine()) != null) {
                    err.append(line).append('\n');
                }
            }

            int code = process.waitFor();
            return new CommandResult(code, out.toString(), err.toString());
        } catch (Throwable t) {
            return new CommandResult(-1, "", t.getMessage() != null ? t.getMessage() : "su failed");
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    private static final class CommandResult {
        final int exitCode;
        final String output;
        final String error;

        CommandResult(int exitCode, String output, String error) {
            this.exitCode = exitCode;
            this.output = output;
            this.error = error;
        }
    }
}
