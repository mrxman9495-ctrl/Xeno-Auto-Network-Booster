package com.xeno.networkbooster;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/** Root operations: only verified, reversible sysctl changes. No modem/NV/IMEI/radio changes. */
public class RootEngine {
    public static class Result {
        public final int code; public final String out;
        Result(int c, String o) { code = c; out = o; }
        public boolean ok() { return code == 0; }
    }

    public static Result sh(String cmd, boolean root) {
        try {
            Process p = root
                ? new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
                : new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            int code = p.waitFor();
            return new Result(code, sb.toString().trim());
        } catch (Exception e) {
            return new Result(-1, String.valueOf(e.getMessage()));
        }
    }

    public static boolean hasRoot() {
        Result r = sh("id", true);
        return r.ok() && r.out.contains("uid=0");
    }

    public static String sysctl(String key) {
        Result r = sh("cat /proc/sys/" + key.replace('.', '/') + " 2>/dev/null", false);
        if (!r.ok() || r.out.isEmpty()) r = sh("sysctl -n " + key + " 2>/dev/null", true);
        return r.ok() ? r.out.trim() : "";
    }

    private static boolean setSysctl(String key, String value) {
        Result r = sh("sysctl -w " + key + "='" + value + "'", true);
        if (!r.ok()) r = sh("echo '" + value + "' > /proc/sys/" + key.replace('.', '/'), true);
        return sysctl(key).replaceAll("\\s+", " ").equals(value.replaceAll("\\s+", " "));
    }

    static final String[] KEYS = {
        "net.ipv4.tcp_congestion_control",
        "net.ipv4.tcp_window_scaling",
        "net.ipv4.tcp_rmem",
        "net.ipv4.tcp_wmem"
    };

    public static String diagnostics() {
        StringBuilder sb = new StringBuilder();
        sb.append("Root: ").append(hasRoot() ? "AVAILABLE (uid=0)" : "NOT AVAILABLE").append('\n');
        sb.append("Android: ").append(android.os.Build.VERSION.RELEASE)
          .append(" (API ").append(android.os.Build.VERSION.SDK_INT).append(")\n");
        sb.append("Device: ").append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL).append('\n');
        sb.append("Arch: ").append(android.os.Build.SUPPORTED_ABIS.length > 0 ? android.os.Build.SUPPORTED_ABIS[0] : "?").append('\n');
        String avail = sysctl("net.ipv4.tcp_available_congestion_control");
        sb.append("TCP available: ").append(avail.isEmpty() ? "NOT SUPPORTED / unreadable" : avail).append('\n');
        sb.append("TCP current: ").append(orNS(sysctl(KEYS[0]))).append('\n');
        sb.append("BBR: ").append(avail.contains("bbr") ? "SUPPORTED" : "NOT SUPPORTED").append('\n');
        sb.append("Window scaling: ").append(orNS(sysctl(KEYS[1]))).append('\n');
        sb.append("tcp_rmem: ").append(orNS(sysctl(KEYS[2]))).append('\n');
        sb.append("tcp_wmem: ").append(orNS(sysctl(KEYS[3]))).append('\n');
        Result q = sh("tc qdisc show 2>/dev/null | head -5", true);
        sb.append("Qdisc: ").append(q.ok() && !q.out.isEmpty() ? q.out.replace('\n', ';') : "NOT SUPPORTED / unreadable").append('\n');
        Result dns = sh("getprop net.dns1; getprop net.dns2; settings get global private_dns_mode; settings get global private_dns_specifier", false);
        sb.append("DNS (dns1/dns2/private mode/host): ").append(dns.out.replace('\n', ' ')).append('\n');
        Result iface = sh("ip -brief addr 2>/dev/null | head -8", false);
        sb.append("Interfaces:\n").append(iface.ok() && !iface.out.isEmpty() ? iface.out : "NOT SUPPORTED");
        return sb.toString();
    }

    private static String orNS(String s) { return s == null || s.isEmpty() ? "NOT SUPPORTED" : s; }

    /** Apply only supported settings; backup first; verify each; rollback all on any failure. Returns log lines. */
    public static List<String> applyBoost(Context ctx) {
        List<String> log = new ArrayList<>();
        if (!hasRoot()) { log.add("Root NOT AVAILABLE - no changes made"); return log; }
        SharedPreferences p = ctx.getSharedPreferences("xeno_booster", Context.MODE_PRIVATE);
        SharedPreferences.Editor e = p.edit();
        for (String k : KEYS) {
            String cur = sysctl(k);
            if (!cur.isEmpty() && !p.contains("backup_" + k)) e.putString("backup_" + k, cur);
        }
        e.apply();
        log.add("Original settings backed up");

        String avail = sysctl("net.ipv4.tcp_available_congestion_control");
        List<String[]> plan = new ArrayList<>();
        if (avail.contains("bbr")) plan.add(new String[]{KEYS[0], "bbr"});
        else if (avail.contains("cubic")) plan.add(new String[]{KEYS[0], "cubic"});
        else log.add("TCP congestion: NOT SUPPORTED (no bbr/cubic listed)");
        if (!sysctl(KEYS[1]).isEmpty()) plan.add(new String[]{KEYS[1], "1"});
        else log.add("Window scaling: NOT SUPPORTED");
        if (!sysctl(KEYS[2]).isEmpty()) plan.add(new String[]{KEYS[2], "4096 87380 6291456"});
        if (!sysctl(KEYS[3]).isEmpty()) plan.add(new String[]{KEYS[3], "4096 16384 4194304"});

        boolean allOk = true;
        for (String[] step : plan) {
            boolean ok = setSysctl(step[0], step[1]);
            log.add(step[0] + " -> " + step[1] + " : " + (ok ? "VERIFIED" : "FAILED"));
            if (!ok) allOk = false;
        }
        if (!allOk) {
            log.add("A change failed - rolling back to original settings");
            log.addAll(restore(ctx));
            p.edit().putBoolean("boost_active", false).apply();
        } else {
            p.edit().putBoolean("boost_active", true).apply();
            log.add("BOOST ACTIVE (verified)");
        }
        return log;
    }

    public static List<String> restore(Context ctx) {
        List<String> log = new ArrayList<>();
        SharedPreferences p = ctx.getSharedPreferences("xeno_booster", Context.MODE_PRIVATE);
        if (!hasRoot()) { log.add("Root NOT AVAILABLE - cannot restore"); return log; }
        boolean any = false;
        for (String k : KEYS) {
            String orig = p.getString("backup_" + k, null);
            if (orig == null) continue;
            any = true;
            boolean ok = setSysctl(k, orig);
            log.add("Restore " + k + " -> " + orig + " : " + (ok ? "VERIFIED" : "FAILED"));
        }
        if (!any) log.add("No backup found - nothing was changed by this app");
        p.edit().putBoolean("boost_active", false).apply();
        return log;
    }
}
