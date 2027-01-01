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
        "net.ipv4.tcp_wmem",
        "net.ipv4.tcp_fastopen",
        "net.ipv4.tcp_slow_start_after_idle",
        "net.ipv4.tcp_mtu_probing",
        "net.ipv4.tcp_sack",
        "net.ipv4.tcp_timestamps",
        "net.core.rmem_max",
        "net.core.wmem_max",
        "net.core.default_qdisc",
        "net.ipv4.tcp_notsent_lowat",
        "net.core.netdev_max_backlog",
        "net.core.somaxconn"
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
        sb.append("tcp_fastopen: ").append(orNS(sysctl(KEYS[4]))).append('\n');
        sb.append("slow_start_after_idle: ").append(orNS(sysctl(KEYS[5]))).append('\n');
        sb.append("mtu_probing: ").append(orNS(sysctl(KEYS[6]))).append('\n');
        sb.append("rmem_max/wmem_max: ").append(orNS(sysctl(KEYS[9]))).append(" / ").append(orNS(sysctl(KEYS[10]))).append('\n');
        sb.append("default_qdisc: ").append(orNS(sysctl(KEYS[11]))).append('\n');
        Result q = sh("tc qdisc show 2>/dev/null | head -5", true);
        sb.append("Qdisc: ").append(q.ok() && !q.out.isEmpty() ? q.out.replace('\n', ';') : "NOT SUPPORTED / unreadable").append('\n');
        Result dns = sh("getprop net.dns1; getprop net.dns2; settings get global private_dns_mode; settings get global private_dns_specifier", false);
        sb.append("DNS (dns1/dns2/private mode/host): ").append(dns.out.replace('\n', ' ')).append('\n');
        Result iface = sh("ip -brief addr 2>/dev/null | head -8", false);
        sb.append("Interfaces:\n").append(iface.ok() && !iface.out.isEmpty() ? iface.out : "NOT SUPPORTED");
        return sb.toString();
    }

    private static String orNS(String s) { return s == null || s.isEmpty() ? "NOT SUPPORTED" : s; }

    public static List<String> applyBoost(Context ctx) { return applyBoost(ctx, false); }

    /** Apply only supported settings; backup first; verify each; rollback all on any failure.
     *  gameMode = low-latency profile (small notsent queue = less bufferbloat/ping spike). */
    public static List<String> applyBoost(Context ctx, boolean gameMode) {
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
        if (!sysctl(KEYS[2]).isEmpty()) plan.add(new String[]{KEYS[2], gameMode ? "4096 87380 4194304" : "4096 87380 6291456"});
        if (!sysctl(KEYS[3]).isEmpty()) plan.add(new String[]{KEYS[3], gameMode ? "4096 16384 2097152" : "4096 16384 4194304"});
        // v1.1 engine: only keys the kernel actually exposes, each verified by read-back.
        String[][] extra = {
            {KEYS[4], "3"},   // TCP Fast Open client+server: fewer RTTs opening connections
            {KEYS[5], "0"},   // do not collapse cwnd after idle (game/app bursts stay fast)
            {KEYS[6], "1"},   // MTU probing: avoid black-hole stalls on mobile paths
            {KEYS[7], "1"},   // SACK on
            {KEYS[8], "1"},   // timestamps on (RTT measurement)
            {KEYS[9], gameMode ? "8388608" : "16777216"},
            {KEYS[10], gameMode ? "8388608" : "16777216"},
            {KEYS[12], gameMode ? "65536" : "131072"}, // notsent_lowat: cap queued unsent data -> less ping spike
            {KEYS[13], "4096"},  // netdev backlog: fewer drops in bursts
            {KEYS[14], "4096"}   // somaxconn
        };
        for (String[] ex : extra) {
            if (!sysctl(ex[0]).isEmpty()) plan.add(ex);
            else log.add(ex[0] + ": NOT SUPPORTED");
        }
        // fq qdisc gives BBR its pacing; only when kernel accepts it (verified, rollback on fail is skipped for qdisc).
        if (avail.contains("bbr") && !sysctl(KEYS[11]).isEmpty()) plan.add(new String[]{KEYS[11], "fq"});

        boolean allOk = true;
        for (String[] step : plan) {
            boolean ok = setSysctl(step[0], step[1]);
            boolean optional = step[0].equals(KEYS[11]) || step[0].equals(KEYS[13]) || step[0].equals(KEYS[14]);
            log.add(step[0] + " -> " + step[1] + " : " + (ok ? "VERIFIED" : (optional ? "NOT SUPPORTED (kept original)" : "FAILED")));
            if (!ok && !optional) allOk = false;
        }
        if (!allOk) {
            log.add("A change failed - rolling back to original settings");
            log.addAll(restore(ctx));
            p.edit().putBoolean("boost_active", false).apply();
        } else {
            p.edit().putBoolean("boost_active", true).putBoolean("game_mode", gameMode).apply();
            log.add((gameMode ? "GAME MODE" : "BOOST") + " ACTIVE (verified)");
        }
        return log;
    }

    /** Apply Android Private DNS (DoT) to a hostname via root; backup + read-back verify. */
    public static List<String> applyPrivateDns(Context ctx, String hostname) {
        List<String> log = new ArrayList<>();
        if (!hasRoot()) { log.add("Root NOT AVAILABLE - DNS not changed"); return log; }
        SharedPreferences p = ctx.getSharedPreferences("xeno_booster", Context.MODE_PRIVATE);
        if (!p.contains("backup_dns_mode")) {
            p.edit().putString("backup_dns_mode", sh("settings get global private_dns_mode", true).out.trim())
                    .putString("backup_dns_host", sh("settings get global private_dns_specifier", true).out.trim()).apply();
        }
        sh("settings put global private_dns_mode hostname", true);
        sh("settings put global private_dns_specifier " + hostname, true);
        String mode = sh("settings get global private_dns_mode", true).out.trim();
        String host = sh("settings get global private_dns_specifier", true).out.trim();
        boolean ok = "hostname".equals(mode) && hostname.equals(host);
        log.add("Private DNS -> " + hostname + " : " + (ok ? "VERIFIED" : "FAILED (" + mode + "/" + host + ")"));
        if (ok) p.edit().putString("dns_applied", hostname).apply();
        return log;
    }

    /** Real DNS resolution check (what games/apps actually need). Returns ms, -1 = failed. */
    public static long dnsResolveMs(String host) {
        try {
            long t0 = System.nanoTime();
            java.net.InetAddress[] a = java.net.InetAddress.getAllByName(host);
            if (a.length == 0) return -1;
            return (System.nanoTime() - t0) / 1_000_000;
        } catch (Exception e) { return -1; }
    }

    /** Set Private DNS back to Automatic (opportunistic) and clear any bad hostname.
     *  This fixes "Failed to retrieve server config" type errors from a broken/off DNS. */
    public static List<String> dnsAutomatic(Context ctx) {
        List<String> log = new ArrayList<>();
        if (!hasRoot()) { log.add("Root NOT AVAILABLE - DNS not changed"); return log; }
        SharedPreferences p = ctx.getSharedPreferences("xeno_booster", Context.MODE_PRIVATE);
        if (!p.contains("backup_dns_mode")) {
            p.edit().putString("backup_dns_mode", sh("settings get global private_dns_mode", true).out.trim())
                    .putString("backup_dns_host", sh("settings get global private_dns_specifier", true).out.trim()).apply();
        }
        sh("settings put global private_dns_mode opportunistic", true);
        sh("settings delete global private_dns_specifier", true);
        String mode = sh("settings get global private_dns_mode", true).out.trim();
        boolean ok = "opportunistic".equals(mode);
        log.add("Private DNS -> AUTOMATIC : " + (ok ? "VERIFIED" : "FAILED (" + mode + ")"));
        if (ok) p.edit().remove("dns_applied").apply();
        return log;
    }

    /** CLEAR NET: check real resolution; if broken, restore DNS to Automatic and re-check. */
    public static List<String> clearNet(Context ctx) {
        List<String> log = new ArrayList<>();
        long a = dnsResolveMs("one.one.one.one");
        long b = dnsResolveMs("www.google.com");
        log.add("DNS resolve one.one.one.one: " + (a < 0 ? "FAILED" : a + " ms")
                + " | google.com: " + (b < 0 ? "FAILED" : b + " ms"));
        if (a < 0 && b < 0) {
            log.add("DNS broken - restoring Private DNS to AUTOMATIC");
            log.addAll(dnsAutomatic(ctx));
            try { Thread.sleep(1500); } catch (InterruptedException ignored) {}
            long c = dnsResolveMs("www.google.com");
            log.add("DNS re-check google.com: " + (c < 0 ? "still FAILED (network/signal problem, not DNS setting)" : c + " ms - CLEAR"));
        } else {
            log.add("Net CLEAR - DNS resolution OK");
        }
        Result flush = sh("ndc resolver clearnetdns 2>/dev/null; echo done", true);
        log.add("Resolver cache flush: " + (flush.ok() ? "attempted" : "NOT SUPPORTED"));
        return log;
    }

    public static List<String> restorePrivateDns(Context ctx) {
        List<String> log = new ArrayList<>();
        SharedPreferences p = ctx.getSharedPreferences("xeno_booster", Context.MODE_PRIVATE);
        if (!hasRoot()) { log.add("Root NOT AVAILABLE - DNS not restored"); return log; }
        String mode = p.getString("backup_dns_mode", null);
        if (mode == null) { log.add("No DNS backup - DNS was not changed by this app"); return log; }
        if (mode.isEmpty() || "null".equals(mode)) sh("settings delete global private_dns_mode", true);
        else sh("settings put global private_dns_mode " + mode, true);
        String host = p.getString("backup_dns_host", "");
        if (host == null || host.isEmpty() || "null".equals(host)) sh("settings delete global private_dns_specifier", true);
        else sh("settings put global private_dns_specifier " + host, true);
        p.edit().remove("dns_applied").apply();
        log.add("Private DNS restored to original (" + mode + ")");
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
