package com.orbit.menu;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Small helper around a root shell (su). Used for /proc/<pid>/maps and
 * /proc/<pid>/mem access, and for listing processes. Every command built by
 * this app contains only validated numeric values or fixed strings.
 */
final class RootShell {
    static final class Result {
        final int code;
        final String out;
        final String err;
        final byte[] bytes;

        Result(int code, byte[] bytes, String err) {
            this.code = code;
            this.bytes = bytes == null ? new byte[0] : bytes;
            this.out = new String(this.bytes, StandardCharsets.UTF_8);
            this.err = err == null ? "" : err;
        }
    }

    static final class Proc {
        final int pid;
        final String name;

        Proc(int pid, String name) {
            this.pid = pid;
            this.name = name;
        }
    }

    private static volatile Boolean rootCache;

    private RootShell() { }

    static Result exec(String command, int timeoutMs) {
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder("su", "-c", command);
            pb.redirectErrorStream(false);
            p = pb.start();
            final Process proc = p;
            final ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
            final ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
            Thread outReader = new Thread(() -> copy(proc, proc.getInputStream(), outBuf), "orbit-su-out");
            Thread errReader = new Thread(() -> copy(proc, proc.getErrorStream(), errBuf), "orbit-su-err");
            outReader.setDaemon(true);
            errReader.setDaemon(true);
            outReader.start();
            errReader.start();

            long deadline = System.currentTimeMillis() + Math.max(500, timeoutMs);
            boolean finished = false;
            while (System.currentTimeMillis() < deadline) {
                try {
                    proc.exitValue();
                    finished = true;
                    break;
                } catch (IllegalThreadStateException stillRunning) {
                    try {
                        Thread.sleep(20L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            if (!finished) {
                try { proc.destroy(); } catch (Exception ignored) { }
                try { outReader.join(300); errReader.join(300); } catch (InterruptedException ignored) { }
                return new Result(-1, outBuf.toByteArray(), "timeout");
            }
            try { outReader.join(1000); } catch (InterruptedException ignored) { }
            try { errReader.join(1000); } catch (InterruptedException ignored) { }
            int code;
            try {
                code = proc.exitValue();
            } catch (Exception e) {
                code = -1;
            }
            return new Result(code, outBuf.toByteArray(), new String(errBuf.toByteArray(), StandardCharsets.UTF_8));
        } catch (Throwable t) {
            if (p != null) {
                try { p.destroy(); } catch (Exception ignored) { }
            }
            return new Result(-1, new byte[0], t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void copy(Process proc, InputStream in, ByteArrayOutputStream out) {
        byte[] buf = new byte[8192];
        try {
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (Throwable ignored) {
        } finally {
            try { in.close(); } catch (Throwable ignored) { }
        }
    }

    static boolean isRootAvailable() {
        Boolean cached = rootCache;
        if (cached != null) return cached;
        Result r = exec("id", 4000);
        boolean ok = r.code == 0 && r.out.contains("uid=0");
        rootCache = ok;
        return ok;
    }

    static void resetCache() {
        rootCache = null;
    }

    static List<Proc> listProcesses() {
        Result r = exec("ps -A -o PID,NAME", 6000);
        List<Proc> parsed = parsePs(r);
        if (parsed.isEmpty()) {
            r = exec("ps -A", 6000);
            parsed = parsePs(r);
        }
        if (parsed.isEmpty()) {
            Result err = exec("ps", 6000);
            parsed = parsePs(err);
        }
        Collections.sort(parsed, new Comparator<Proc>() {
            @Override
            public int compare(Proc a, Proc b) {
                boolean ap = looksLikePackage(a.name);
                boolean bp = looksLikePackage(b.name);
                if (ap != bp) return ap ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return parsed;
    }

    private static List<Proc> parsePs(Result r) {
        List<Proc> list = new ArrayList<>();
        if (r == null || r.out.isEmpty()) return list;
        Set<Integer> seen = new HashSet<>();
        String[] lines = r.out.split("\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            String lower = line.toLowerCase();
            if (lower.startsWith("user") || lower.startsWith("pid")
                    || lower.contains("bad pid") || lower.contains("usage:")) {
                continue;
            }
            String[] parts = line.split("\\s+");
            if (parts.length < 2) continue;
            int pid = -1;
            for (String part : parts) {
                if (isDigits(part)) {
                    try {
                        int v = Integer.parseInt(part);
                        if (v > 0) {
                            pid = v;
                            break;
                        }
                    } catch (NumberFormatException ignored) { }
                }
            }
            if (pid <= 0) continue;
            String name = parts[parts.length - 1];
            if (name.equals(String.valueOf(pid)) && parts.length >= 2) name = parts[parts.length - 2];
            if (name.isEmpty() || !seen.add(pid)) continue;
            list.add(new Proc(pid, name));
        }
        return list;
    }

    static boolean isDigits(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    static boolean looksLikePackage(String name) {
        if (name == null) return false;
        String n = name.trim();
        if (n.isEmpty() || n.startsWith("[")) return false;
        int dot = n.indexOf('.');
        if (dot <= 0 || dot == n.length() - 1) return false;
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_';
            if (!ok) return false;
        }
        return true;
    }
}
