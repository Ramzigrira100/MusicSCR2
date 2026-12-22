package com.orbit.menu;

import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Root-based memory read / write / scan through /proc/<pid>/maps and
 * /proc/<pid>/mem. Requires a working su binary (Magisk / KernelSU / APatch).
 */
final class MemoryPatcher {
    static final int TYPE_HEX = 0;
    static final int TYPE_DWORD = 1;
    static final int TYPE_QWORD = 2;
    static final int TYPE_FLOAT = 3;
    static final int TYPE_DOUBLE = 4;
    static final String[] TYPE_NAMES = {"HEX", "DWORD", "QWORD", "FLOAT", "DOUBLE"};

    static final int MAX_READ = 65536;
    static final int MAX_WRITE = 1024;
    static final int MAX_PATTERN = 256;
    static final int SCAN_CHUNK = 256 * 1024;
    static final int MAX_DUMP = 32 * 1024 * 1024;

    static final class BatchOp {
        final long address;
        final byte[] data;

        BatchOp(long address, byte[] data) {
            this.address = address;
            this.data = data == null ? new byte[0] : data.clone();
        }
    }

    static final class Region {
        final long start;
        final long end;
        final String perms;
        final String path;

        Region(long start, long end, String perms, String path) {
            this.start = start;
            this.end = end;
            this.perms = perms;
            this.path = path;
        }

        long size() { return end - start; }
    }

    static final class ScanResult {
        final List<Long> addresses;
        final long bytesScanned;
        final int regionsScanned;

        ScanResult(List<Long> addresses, long bytesScanned, int regionsScanned) {
            this.addresses = addresses;
            this.bytesScanned = bytesScanned;
            this.regionsScanned = regionsScanned;
        }
    }

    static final class Patch {
        final int pid;
        final long address;
        final byte[] original;
        final byte[] patched;
        volatile boolean active = true;

        Patch(int pid, long address, byte[] original, byte[] patched) {
            this.pid = pid;
            this.address = address;
            this.original = original.clone();
            this.patched = patched.clone();
        }
    }

    private MemoryPatcher() { }

    // ---------- Address / value parsing ----------

    static long parseAddress(String input) {
        if (input == null) throw new IllegalArgumentException("العنوان فارغ");
        String s = input.trim().toLowerCase(Locale.US).replace("_", "");
        if (s.isEmpty()) throw new IllegalArgumentException("العنوان فارغ");
        if (s.startsWith("-")) throw new IllegalArgumentException("العنوان سالب");
        try {
            long v;
            if (s.startsWith("0x")) {
                v = Long.parseUnsignedLong(s.substring(2), 16);
            } else {
                try {
                    v = Long.parseLong(s);
                } catch (NumberFormatException decFail) {
                    v = Long.parseUnsignedLong(s, 16);
                }
            }
            if (v == 0) throw new IllegalArgumentException("العنوان 0 غير صالح");
            return v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("عنوان غير صالح: " + input);
        }
    }

    private static long parseNumber(String input, int bits) {
        if (input == null) throw new IllegalArgumentException("القيمة فارغة");
        String s = input.trim().toLowerCase(Locale.US).replace("_", "");
        if (s.isEmpty()) throw new IllegalArgumentException("القيمة فارغة");
        boolean negative = s.startsWith("-");
        String body = negative ? s.substring(1).trim() : s;
        try {
            long v;
            if (body.startsWith("0x")) {
                v = Long.parseUnsignedLong(body.substring(2), 16);
                if (negative) v = -v;
            } else {
                try {
                    v = Long.parseLong(s);
                } catch (NumberFormatException decFail) {
                    if (negative) throw decFail;
                    v = Long.parseUnsignedLong(body, 16);
                }
            }
            if (bits == 32) {
                long u = v & 0xFFFFFFFFL;
                if (!negative && v < 0) throw new IllegalArgumentException("تجاوز 32-bit");
                return u;
            }
            return v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("رقم غير صالح: " + input);
        }
    }

    /**
     * Converts user input into the exact little-endian bytes written to memory.
     */
    static byte[] encodeValue(String value, int type) {
        switch (type) {
            case TYPE_HEX:
                return parseHexBytes(value);
            case TYPE_DWORD:
                return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                        .putInt((int) parseNumber(value, 32)).array();
            case TYPE_QWORD:
                return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                        .putLong(parseNumber(value, 64)).array();
            case TYPE_FLOAT:
                if (value == null || value.trim().isEmpty()) {
                    throw new IllegalArgumentException("قيمة float فارغة");
                }
                try {
                    float f = Float.parseFloat(value.trim());
                    return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
                            .putFloat(f).array();
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("float غير صالح: " + value);
                }
            case TYPE_DOUBLE:
                if (value == null || value.trim().isEmpty()) {
                    throw new IllegalArgumentException("قيمة double فارغة");
                }
                try {
                    double d = Double.parseDouble(value.trim());
                    return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                            .putDouble(d).array();
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("double غير صالح: " + value);
                }
            default:
                throw new IllegalArgumentException("نوع غير معروف");
        }
    }

    static byte[] parseHexBytes(String input) {
        if (input == null) throw new IllegalArgumentException("بايتات HEX فارغة");
        String s = input.trim();
        if (s.startsWith("0x") || s.startsWith("0X")) s = s.substring(2);
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ' || c == ',' || c == ':' || c == '-' || c == '_' || c == '\n' || c == '\t') continue;
            clean.append(c);
        }
        if (clean.length() == 0) throw new IllegalArgumentException("بايتات HEX فارغة");
        if ((clean.length() & 1) != 0) clean.append('0');
        int n = clean.length() / 2;
        if (n > MAX_WRITE) throw new IllegalArgumentException("البيانات طويلة جداً");
        byte[] out = new byte[n];
        try {
            for (int i = 0; i < n; i++) {
                int hi = Character.digit(clean.charAt(i * 2), 16);
                int lo = Character.digit(clean.charAt(i * 2 + 1), 16);
                if (hi < 0 || lo < 0) throw new NumberFormatException();
                out[i] = (byte) ((hi << 4) | lo);
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("بايتات HEX غير صالحة");
        }
        return out;
    }

    static String toHex(byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < data.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format(Locale.US, "%02X", data[i] & 0xFF));
        }
        return sb.toString();
    }

    static String formatHexDump(long base, byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (int off = 0; off < data.length; off += 16) {
            sb.append(String.format(Locale.US, "%016x  ", base + off));
            StringBuilder ascii = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                if (off + i < data.length) {
                    int b = data[off + i] & 0xFF;
                    sb.append(String.format(Locale.US, "%02X ", b));
                    ascii.append(b >= 32 && b < 127 ? (char) b : '.');
                } else {
                    sb.append("   ");
                }
            }
            sb.append(' ').append(ascii).append('\n');
        }
        return sb.toString().trim();
    }

    /** Human-readable interpretations of the first bytes read from memory. */
    static String interpret(byte[] data) {
        if (data == null || data.length == 0) return "";
        StringBuilder sb = new StringBuilder("\n--- تفسير القيمة من العنوان ---");
        ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (data.length >= 2) {
            int w = bb.getShort(0) & 0xFFFF;
            sb.append("\nWORD: ").append(w).append("  (0x")
                    .append(Integer.toHexString(w)).append(")");
        }
        if (data.length >= 4) {
            int i = bb.getInt(0);
            float f = bb.getFloat(0);
            sb.append("\nDWORD: ").append(i).append("  (uint: ")
                    .append(i & 0xFFFFFFFFL).append(", 0x")
                    .append(Integer.toHexString(i)).append(")");
            sb.append("\nFLOAT: ").append(f);
        }
        if (data.length >= 8) {
            long q = bb.getLong(0);
            double d = bb.getDouble(0);
            sb.append("\nQWORD: ").append(q).append("  (0x")
                    .append(Long.toHexString(q)).append(")");
            sb.append("\nDOUBLE: ").append(d);
        }
        return sb.toString();
    }

    // ---------- /proc access ----------

    static List<Region> readMaps(int pid) {
        RootShell.Result r = RootShell.exec("cat /proc/" + pid + "/maps", 6000);
        if (r.code != 0) {
            throw new IllegalStateException("تعذّر قراءة maps: " + r.err.trim());
        }
        List<Region> out = new ArrayList<>();
        String[] lines = r.out.split("\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            String[] p = line.split("\\s+", 6);
            if (p.length < 2) continue;
            String[] range = p[0].split("-");
            if (range.length != 2) continue;
            try {
                long start = Long.parseUnsignedLong(range[0], 16);
                long end = Long.parseUnsignedLong(range[1], 16);
                if (end <= start) continue;
                out.add(new Region(start, end, p[1], p.length > 5 ? p[5] : ""));
            } catch (NumberFormatException ignored) { }
        }
        return out;
    }

    static byte[] readMemory(int pid, long address, int length) throws IOException {
        if (pid <= 0) throw new IOException("PID غير صالح");
        if (address <= 0) throw new IOException("العنوان غير صالح");
        if (length <= 0 || length > MAX_READ) throw new IOException("الطول غير صالح");
        String cmd = "dd if=/proc/" + pid + "/mem bs=1 skip="
                + Long.toUnsignedString(address) + " count=" + length + " 2>/dev/null";
        RootShell.Result r = RootShell.exec(cmd, 8000);
        if (r.code != 0 || r.bytes.length != length) {
            throw new IOException("فشل قراءة الذاكرة (code=" + r.code + ", got="
                    + r.bytes.length + "/" + length + ")");
        }
        return r.bytes;
    }

    static void writeMemory(int pid, long address, byte[] data) throws IOException {
        if (pid <= 0) throw new IOException("PID غير صالح");
        if (address <= 0) throw new IOException("العنوان غير صالح");
        if (data == null || data.length == 0 || data.length > MAX_WRITE) {
            throw new IOException("حجم البيانات غير صالح");
        }
        StringBuilder esc = new StringBuilder();
        for (int i = 0; i < data.length; i++) {
            esc.append(String.format(Locale.US, "\\%03o", data[i] & 0xFF));
        }
        String cmd = "printf '" + esc + "' | dd of=/proc/" + pid + "/mem bs=1 seek="
                + Long.toUnsignedString(address) + " conv=notrunc 2>&1";
        RootShell.Result r = RootShell.exec(cmd, 8000);
        if (r.code != 0) {
            throw new IOException("فشل الكتابة (code=" + r.code + "): " + r.out.trim());
        }
        byte[] check = readMemory(pid, address, data.length);
        if (!Arrays.equals(check, data)) {
            throw new IOException("فشل التحقق بعد الكتابة: " + toHex(check));
        }
    }

    /**
     * Reads several small values in one root command per chunk. Used by the
     * multi-stage filter (changed / unchanged / increased / decreased / equals).
     * Failed reads are returned as null in the corresponding slot.
     */
    static List<byte[]> readBatch(int pid, List<Long> addresses, int length) throws IOException {
        if (pid <= 0) throw new IOException("PID غير صالح");
        if (length <= 0 || length > MAX_WRITE) throw new IOException("الطول غير صالح");
        List<byte[]> out = new ArrayList<>();
        if (addresses == null || addresses.isEmpty()) return out;
        for (int i = 0; i < addresses.size(); i++) out.add(null);
        final int group = 250;
        for (int start = 0; start < addresses.size(); start += group) {
            int end = Math.min(addresses.size(), start + group);
            StringBuilder cmd = new StringBuilder();
            for (int i = start; i < end; i++) {
                cmd.append("(dd if=/proc/").append(pid).append("/mem bs=1 skip=")
                        .append(Long.toUnsignedString(addresses.get(i)))
                        .append(" count=").append(length)
                        .append(" 2>/dev/null | base64; echo; echo '#M#');");
            }
            RootShell.Result r = RootShell.exec(cmd.toString(), 20000);
            ByteArrayOutputStream b64 = new ByteArrayOutputStream();
            int idx = start;
            for (String raw : r.out.split("\n")) {
                String line = raw.trim();
                if (line.equals("#M#")) {
                    if (idx < end) {
                        byte[] data = b64.size() > 0
                                ? decodeBase64(b64.toByteArray()) : new byte[0];
                        if (data.length == length) out.set(idx, data);
                    }
                    idx++;
                    b64.reset();
                    if (idx >= end) break;
                } else if (!line.isEmpty() && idx < end) {
                    byte[] lb = line.getBytes(StandardCharsets.US_ASCII);
                    b64.write(lb, 0, lb.length);
                }
            }
        }
        return out;
    }

    /**
     * Writes many addresses in one root command per chunk. Returns the list of
     * addresses that failed (write error or verification mismatch).
     */
    static List<Long> writeOps(int pid, List<BatchOp> ops, boolean verify) throws IOException {
        List<Long> failed = new ArrayList<>();
        if (ops == null || ops.isEmpty()) return failed;
        if (pid <= 0) throw new IOException("PID غير صالح");
        Set<Long> failedSet = new HashSet<>();
        int index = 0;
        while (index < ops.size()) {
            StringBuilder cmd = new StringBuilder();
            int chunkOps = 0;
            while (index < ops.size() && chunkOps < 100) {
                BatchOp op = ops.get(index);
                if (op.data == null || op.data.length == 0 || op.data.length > MAX_WRITE) {
                    if (failedSet.add(op.address)) failed.add(op.address);
                    index++;
                    continue;
                }
                StringBuilder esc = new StringBuilder();
                for (int b = 0; b < op.data.length; b++) {
                    esc.append(String.format(Locale.US, "\\%03o", op.data[b] & 0xFF));
                }
                String addr = Long.toUnsignedString(op.address);
                String entry = "(printf '" + esc + "' | dd of=/proc/" + pid
                        + "/mem bs=1 seek=" + addr
                        + " conv=notrunc 2>/dev/null && echo '#OK:" + addr
                        + "#' || echo '#F:" + addr + "#');";
                if (cmd.length() > 0 && cmd.length() + entry.length() > 60000) break;
                cmd.append(entry);
                chunkOps++;
                index++;
            }
            if (cmd.length() == 0) continue;
            RootShell.Result r = RootShell.exec(cmd.toString(), 25000);
            for (String raw : r.out.split("\n")) {
                String line = raw.trim();
                if (line.startsWith("#F:") && line.endsWith("#")) {
                    try {
                        long a = Long.parseUnsignedLong(line.substring(3, line.length() - 1), 10);
                        if (failedSet.add(a)) failed.add(a);
                    } catch (NumberFormatException ignored) { }
                }
            }
        }
        if (verify) {
            Map<Integer, List<Integer>> byLen = new LinkedHashMap<>();
            for (int i = 0; i < ops.size(); i++) {
                BatchOp op = ops.get(i);
                if (op.data == null || op.data.length == 0 || failedSet.contains(op.address)) continue;
                List<Integer> list = byLen.get(op.data.length);
                if (list == null) {
                    list = new ArrayList<>();
                    byLen.put(op.data.length, list);
                }
                list.add(i);
            }
            for (Map.Entry<Integer, List<Integer>> e : byLen.entrySet()) {
                int len = e.getKey();
                List<Integer> idxs = e.getValue();
                List<Long> addrs = new ArrayList<>();
                for (Integer idx : idxs) addrs.add(ops.get(idx).address);
                List<byte[]> now = readBatch(pid, addrs, len);
                for (int j = 0; j < idxs.size(); j++) {
                    BatchOp op = ops.get(idxs.get(j));
                    byte[] got = j < now.size() ? now.get(j) : null;
                    if (got == null || !Arrays.equals(got, op.data)) {
                        if (failedSet.add(op.address)) failed.add(op.address);
                    }
                }
            }
        }
        return failed;
    }

    /** Writes the same bytes to many addresses (batch edit) with optional verify. */
    static List<Long> writeBatch(int pid, List<Long> addresses, byte[] data, boolean verify)
            throws IOException {
        List<BatchOp> ops = new ArrayList<>();
        if (addresses != null) {
            for (Long a : addresses) {
                if (a != null) ops.add(new BatchOp(a, data));
            }
        }
        return writeOps(pid, ops, verify);
    }

    /** Dumps a memory range to Download/OrbitDumps via root. Returns the saved path. */
    static String dumpMemory(int pid, long address, int length) throws IOException {
        if (pid <= 0) throw new IOException("PID غير صالح");
        if (address <= 0) throw new IOException("العنوان غير صالح");
        if (length <= 0 || length > MAX_DUMP) throw new IOException("طول Dump غير صالح");
        String dir = "/storage/emulated/0/Download/OrbitDumps";
        String name = "orbit_" + pid + "_" + Long.toHexString(address)
                + "_" + System.currentTimeMillis() + ".bin";
        String path = dir + "/" + name;
        String cmd = "mkdir -p " + dir + " && dd if=/proc/" + pid + "/mem bs=1 skip="
                + Long.toUnsignedString(address) + " count=" + length
                + " of='" + path + "' 2>/dev/null; chmod 644 '" + path
                + "' 2>/dev/null; ls -l '" + path + "' 2>/dev/null";
        RootShell.Result r = RootShell.exec(cmd, 40000);
        if (!r.out.contains(name)) {
            String detail = r.err.trim().isEmpty() ? r.out.trim() : r.err.trim();
            throw new IOException("فشل حفظ Dump: " + detail);
        }
        return path;
    }

    /**
     * Scans readable+writable regions of the target process for the pattern.
     * Reading is done in chunks through one root command using base64 output,
     * keeping the cost low even when several megabytes are scanned.
     */
    static ScanResult scan(int pid, byte[] pattern, int maxResults, long maxBytes) throws IOException {
        return scan(pid, pattern, maxResults, maxBytes, 0L, Long.MAX_VALUE);
    }

    /**
     * Same scan restricted to [rangeStart, rangeEnd]. Anonymous heap regions are
     * scanned first because game values usually live there.
     */
    static ScanResult scan(int pid, byte[] pattern, int maxResults, long maxBytes,
                           long rangeStart, long rangeEnd) throws IOException {
        if (pid <= 0) throw new IOException("PID غير صالح");
        if (pattern == null || pattern.length == 0 || pattern.length > MAX_PATTERN) {
            throw new IOException("النمط غير صالح");
        }
        List<Region> maps = readMaps(pid);
        List<Region> ordered = new ArrayList<>();
        for (Region reg : maps) {
            if (isScanCandidate(reg, rangeStart, rangeEnd) && isAnonymous(reg)) ordered.add(reg);
        }
        for (Region reg : maps) {
            if (isScanCandidate(reg, rangeStart, rangeEnd) && !isAnonymous(reg)) ordered.add(reg);
        }
        List<Long> planAddr = new ArrayList<>();
        List<Integer> planLen = new ArrayList<>();
        long budget = Math.max(SCAN_CHUNK, maxBytes);
        long planned = 0;
        int regionCount = 0;
        for (Region reg : ordered) {
            long start = Math.max(reg.start, rangeStart);
            long end = Math.min(reg.end, rangeEnd);
            long remaining = end - start;
            long pos = start;
            boolean used = false;
            while (remaining >= pattern.length && planned < budget) {
                int chunk = (int) Math.min((long) SCAN_CHUNK, remaining);
                long leftBudget = budget - planned;
                if (chunk > leftBudget) chunk = (int) leftBudget;
                if (chunk < pattern.length) break;
                planAddr.add(pos);
                planLen.add(chunk);
                pos += chunk;
                remaining -= chunk;
                planned += chunk;
                used = true;
            }
            if (used) regionCount++;
            if (planned >= budget) break;
        }
        if (planAddr.isEmpty()) {
            return new ScanResult(new ArrayList<>(), 0, 0);
        }

        StringBuilder cmd = new StringBuilder();
        for (int i = 0; i < planAddr.size(); i++) {
            long addr = planAddr.get(i);
            int len = planLen.get(i);
            cmd.append("(dd if=/proc/").append(pid).append("/mem bs=1 skip=")
                    .append(Long.toUnsignedString(addr)).append(" count=").append(len)
                    .append(" 2>/dev/null | base64; echo; echo '#M:")
                    .append(Long.toUnsignedString(addr)).append("#');");
        }
        RootShell.Result r = RootShell.exec(cmd.toString(), 45000);
        if (r.code != 0 && r.out.isEmpty()) {
            throw new IOException("فشل فحص الذاكرة: " + r.err.trim());
        }

        List<Long> found = new ArrayList<>();
        String[] lines = r.out.split("\n");
        ByteArrayOutputStream b64 = new ByteArrayOutputStream();
        long chunkAddr = -1;
        long bytesScanned = 0;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#M:") && line.endsWith("#")) {
                if (chunkAddr >= 0 && b64.size() > 0) {
                    byte[] data = decodeBase64(b64.toByteArray());
                    bytesScanned += data.length;
                    searchChunk(data, chunkAddr, pattern, found, maxResults);
                }
                b64.reset();
                try {
                    chunkAddr = Long.parseUnsignedLong(line.substring(3, line.length() - 1), 10);
                } catch (NumberFormatException e) {
                    chunkAddr = -1;
                }
                if (found.size() >= maxResults) break;
            } else if (chunkAddr >= 0) {
                byte[] lb = line.getBytes(StandardCharsets.US_ASCII);
                b64.write(lb, 0, lb.length);
            }
        }
        if (found.size() < maxResults && chunkAddr >= 0 && b64.size() > 0) {
            byte[] data = decodeBase64(b64.toByteArray());
            bytesScanned += data.length;
            searchChunk(data, chunkAddr, pattern, found, maxResults);
        }
        return new ScanResult(found, bytesScanned, regionCount);
    }

    private static boolean isScanCandidate(Region reg, long rangeStart, long rangeEnd) {
        if (reg == null || reg.perms == null || reg.perms.length() < 2) return false;
        if (reg.perms.charAt(0) != 'r' || reg.perms.charAt(1) != 'w') return false;
        String path = reg.path == null ? "" : reg.path;
        if (path.startsWith("[v") || path.startsWith("[stack") || path.startsWith("/dev/")) {
            return false;
        }
        return reg.end > rangeStart && reg.start < rangeEnd;
    }

    private static boolean isAnonymous(Region reg) {
        return reg.path == null || reg.path.isEmpty() || reg.path.startsWith("[anon");
    }

    private static byte[] decodeBase64(byte[] ascii) {
        try {
            return Base64.decode(ascii, Base64.DEFAULT);
        } catch (Throwable t) {
            return new byte[0];
        }
    }

    private static void searchChunk(byte[] data, long base, byte[] pattern,
                                    List<Long> found, int maxResults) {
        if (data.length < pattern.length) return;
        int limit = data.length - pattern.length;
        for (int i = 0; i <= limit; i++) {
            boolean match = true;
            for (int j = 0; j < pattern.length; j++) {
                if (data[i + j] != pattern[j]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                found.add(base + i);
                if (found.size() >= maxResults) return;
            }
        }
    }
}
