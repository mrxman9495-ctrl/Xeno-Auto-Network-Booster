package com.xeno.networkbooster;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.TrafficStats;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    static final int BG = Color.rgb(3, 8, 16), CARD = Color.rgb(8, 20, 36),
            BLUE = Color.rgb(0, 191, 255), CYAN = Color.rgb(0, 255, 220), TXT = Color.rgb(225, 240, 255),
            DIM = Color.rgb(140, 175, 205);
    final Handler handler = new Handler(Looper.getMainLooper());
    SharedPreferences prefs;
    TextView tvDown, tvUp, tvPing, tvNet, tvSignal, tvBoostStatus, tvTcp, tvTest, tvHistory, tvLogs, tvDns;
    Button btnPingServer;
    static final String[][] PING_SERVERS = {{"Cloudflare", "1.1.1.1"}, {"Google", "8.8.8.8"}, {"Quad9", "9.9.9.9"}, {"AdGuard", "94.140.14.14"}};
    String pingHost() { return prefs.getString("ping_host", "1.1.1.1"); }
    String pingName() { for (String[] s : PING_SERVERS) if (s[1].equals(pingHost())) return s[0]; return pingHost(); }
    GraphView graph;
    Button btnBoost, btnGame;
    android.net.wifi.WifiManager.WifiLock wifiLock;
    final List<LinearLayout> panels = new ArrayList<>();
    long lastRx = -1, lastTx = -1, lastT = 0;
    int tickCount = 0;
    ConnectivityManager.NetworkCallback netCallback;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("xeno_booster", MODE_PRIVATE);
        requestPerms();
        buildUi();
        handler.post(tick);
        registerAutoEngine();
        log("App started - " + Build.MANUFACTURER + " " + Build.MODEL + " Android " + Build.VERSION.RELEASE);
    }

    void requestPerms() {
        List<String> need = new ArrayList<>();
        String[] perms = {Manifest.permission.READ_PHONE_STATE, Manifest.permission.ACCESS_FINE_LOCATION};
        for (String p : perms) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 7);
    }

    TextView tv(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(16, 8, 16, 8);
        return t;
    }
    LinearLayout card(LinearLayout parent, String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackgroundColor(CARD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(20, 12, 20, 12);
        c.setLayoutParams(lp); c.setPadding(10, 10, 10, 10);
        c.addView(tv(title, 15, BLUE, true));
        parent.addView(c);
        return c;
    }
    Button btn(String s, View.OnClickListener l) {
        Button bt = new Button(this);
        bt.setText(s); bt.setTextColor(Color.BLACK); bt.setBackgroundColor(BLUE);
        bt.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(16, 8, 16, 8); bt.setLayoutParams(lp);
        return bt;
    }

    void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(BG);
        TextView title = tv("⚡ XENO AUTO NETWORK BOOSTER", 21, CYAN, true);
        title.setGravity(Gravity.CENTER); root.addView(title);
        TextView sub = tv("XENO Technology • Root-safe • Real data only", 12, DIM, false);
        sub.setGravity(Gravity.CENTER); root.addView(sub);

        String[] tabs = {"Dashboard", "Boost / TCP", "Speed Test", "Signal", "Logs", "Settings"};
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        LinearLayout tabRow = new LinearLayout(this);
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            Button tb = new Button(this);
            tb.setText(tabs[i]); tb.setTextColor(TXT); tb.setBackgroundColor(CARD);
            tb.setOnClickListener(v -> showPanel(idx));
            tabRow.addView(tb);
        }
        hsv.addView(tabRow); root.addView(hsv);

        FrameLayout frame = new FrameLayout(this);
        frame.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(frame);
        for (int i = 0; i < tabs.length; i++) {
            ScrollView sv = new ScrollView(this);
            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            sv.addView(panel); frame.addView(sv);
            panels.add(panel);
            if (i != 0) sv.setVisibility(View.GONE);
        }

        // Dashboard
        LinearLayout dash = panels.get(0);
        LinearLayout speedCard = card(dash, "LIVE SPEED (real traffic, no speedtest needed)");
        tvDown = tv("↓ Download: --", 24, CYAN, true); speedCard.addView(tvDown);
        tvUp = tv("↑ Upload: --", 20, Color.rgb(0, 255, 170), true); speedCard.addView(tvUp);
        graph = new GraphView(this);
        graph.setLayoutParams(new LinearLayout.LayoutParams(-1, 320));
        speedCard.addView(graph);
        LinearLayout pingCard = card(dash, "PING / JITTER / LOSS");
        tvPing = tv("Measuring…", 16, TXT, false); pingCard.addView(tvPing);
        btnPingServer = btn("Ping server: " + pingName() + " (" + pingHost() + ") - tap to change", v -> {
            int cur = 0;
            for (int i = 0; i < PING_SERVERS.length; i++) if (PING_SERVERS[i][1].equals(pingHost())) cur = i;
            String[] next = PING_SERVERS[(cur + 1) % PING_SERVERS.length];
            prefs.edit().putString("ping_host", next[1]).apply();
            btnPingServer.setText("Ping server: " + next[0] + " (" + next[1] + ") - tap to change");
            log("Ping server: " + next[0] + " " + next[1]);
            measurePing();
        });
        pingCard.addView(btnPingServer);
        LinearLayout netCard = card(dash, "NETWORK");
        tvNet = tv("…", 16, TXT, false); netCard.addView(tvNet);
        btnBoost = btn(prefs.getBoolean("boost_active", false) ? "■ STOP BOOST / RESTORE" : "▶ START BOOST",
                v -> toggleBoost());
        btnBoost.setTextSize(20);
        dash.addView(btnBoost);
        tvBoostStatus = tv(prefs.getBoolean("boost_active", false) ? "Boost: ACTIVE" : "Boost: OFF", 15, BLUE, true);
        dash.addView(tvBoostStatus);
        btnGame = btn(prefs.getBoolean("game_mode", false) && prefs.getBoolean("boost_active", false)
                ? "■ STOP GAME MODE" : "🎮 GAME MODE (low ping, clear net)", v -> toggleGameMode());
        btnGame.setTextSize(18);
        dash.addView(btnGame);
        dash.addView(btn("🧹 CLEAR NET (DNS fix + check)", v -> runClearNet()));
        LinearLayout honest = card(dash, "HONEST LIMIT");
        honest.addView(tv("Engine TCP/DNS tuning kore - signal ba tower bandwidth banate pare na. "
                + "Ping 1000ms+ mane network-ei slow (weak signal/congestion). "
                + "Boost er age-pore ek-i server-e Speed Test kore compare koro.", 13, DIM, false));

        // Boost / TCP
        LinearLayout boost = panels.get(1);
        LinearLayout tcpCard = card(boost, "TCP OPTIMIZER / ROOT DIAGNOSTICS");
        tvTcp = tv("Tap refresh…", 13, TXT, false); tcpCard.addView(tvTcp);
        boost.addView(btn("↻ REFRESH DIAGNOSTICS", v -> refreshTcp()));
        boost.addView(btn("▶ START BOOST (backup + verified apply)", v -> toggleBoost()));
        boost.addView(btn("⟲ RESTORE ORIGINAL SETTINGS", v -> runRestore()));
        LinearLayout dnsCard = card(boost, "DNS TEST (fastest resolver = page/app khula fast)");
        tvDns = tv("Tap DNS TEST…", 14, TXT, false); dnsCard.addView(tvDns);
        boost.addView(btn("▶ DNS TEST", v -> runDnsTest()));
        boost.addView(btn("⚡ APPLY FASTEST DNS (root, verified)", v -> applyFastestDns()));
        boost.addView(btn("🧹 CLEAR NET (DNS check, broken hole auto-fix)", v -> runClearNet()));
        boost.addView(btn("⟲ DNS AUTOMATIC (Private DNS restore)", v -> new Thread(() -> {
            for (String l : RootEngine.dnsAutomatic(this)) log(l);
            handler.post(() -> Toast.makeText(this, "DNS Automatic", Toast.LENGTH_SHORT).show());
        }).start()));
        boost.addView(btn("⟲ RESTORE ORIGINAL DNS", v -> new Thread(() -> {
            for (String l : RootEngine.restorePrivateDns(this)) log(l);
            handler.post(() -> Toast.makeText(this, "DNS restored", Toast.LENGTH_SHORT).show());
        }).start()));

        // Speed test
        LinearLayout test = panels.get(2);
        LinearLayout testCard = card(test, "REAL SPEED TEST (Cloudflare) - separate from live traffic");
        tvTest = tv("Not run yet", 17, TXT, false); testCard.addView(tvTest);
        test.addView(btn("▶ RUN SPEED TEST", v -> runSpeedTest()));
        LinearLayout histCard = card(test, "HISTORY");
        tvHistory = tv(prefs.getString("test_history", "No tests yet"), 13, DIM, false);
        histCard.addView(tvHistory);

        // Signal
        LinearLayout sig = panels.get(3);
        LinearLayout sigCard = card(sig, "SIGNAL ANALYZER");
        tvSignal = tv("…", 16, TXT, false); sigCard.addView(tvSignal);
        sig.addView(btn("↻ REFRESH SIGNAL", v -> refreshSignal()));
        sig.addView(btn("🔐 GRANT LOCATION + PHONE PERMISSION", v -> requestPerms()));
        sig.addView(btn("📍 OPEN LOCATION SETTINGS (GPS ON koro)", v -> {
            try { startActivity(new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)); }
            catch (Exception e) { Toast.makeText(this, "Settings khula gelo na", Toast.LENGTH_SHORT).show(); }
        }));
        LinearLayout sigHelp = card(sig, "BAND / RSRP NA ASLE");
        sigHelp.addView(tv("1) GRANT permission dao\n2) Phone-er Location/GPS switch ON rakho\n"
                + "3) REFRESH SIGNAL chap dao\nTao NOT SUPPORTED asle phone API cell data dicche na - fake number dekhano hobe na.", 13, DIM, false));

        // Logs
        LinearLayout logs = panels.get(4);
        LinearLayout logCard = card(logs, "OPTIMIZATION LOGS");
        tvLogs = tv(prefs.getString("logs", ""), 12, DIM, false); logCard.addView(tvLogs);
        logs.addView(btn("CLEAR LOGS", v -> { prefs.edit().putString("logs", "").apply(); tvLogs.setText(""); }));

        // Settings
        LinearLayout set = panels.get(5);
        LinearLayout setCard = card(set, "SETTINGS");
        CheckBox cbBoot = new CheckBox(this);
        cbBoot.setText("Boot auto-start (only previously approved safe boost)");
        cbBoot.setTextColor(TXT);
        cbBoot.setChecked(prefs.getBoolean("boot_autostart", false));
        cbBoot.setOnCheckedChangeListener((v, on) -> {
            prefs.edit().putBoolean("boot_autostart", on).apply();
            log("Boot auto-start " + (on ? "ON" : "OFF"));
        });
        setCard.addView(cbBoot);
        CheckBox cbMon = new CheckBox(this);
        cbMon.setText("Live speed notification (foreground monitor)");
        cbMon.setTextColor(TXT);
        cbMon.setChecked(prefs.getBoolean("monitor_on", false));
        cbMon.setOnCheckedChangeListener((v, on) -> {
            prefs.edit().putBoolean("monitor_on", on).apply();
            if (on) startMonitor(); else stopService(new Intent(this, MonitorService.class));
        });
        setCard.addView(cbMon);
        setCard.addView(tv("Root changes are sysctl-only, backed up and verified. Modem firmware, NV items, IMEI and radio settings are never touched. Unsupported features show NOT SUPPORTED.", 12, DIM, false));

        setContentView(root);
        refreshSignal(); refreshTcp(); measurePing();
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(req, perms, grants);
        refreshSignal();
    }

    void showPanel(int idx) {
        for (int i = 0; i < panels.size(); i++)
            ((View) panels.get(i).getParent()).setVisibility(i == idx ? View.VISIBLE : View.GONE);
    }

    void startMonitor() {
        Intent i = new Intent(this, MonitorService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }

    final Runnable tick = new Runnable() {
        @Override public void run() {
            long rx = TrafficStats.getTotalRxBytes(), tx = TrafficStats.getTotalTxBytes(), now = System.currentTimeMillis();
            if (lastRx >= 0 && now > lastT) {
                double dt = (now - lastT) / 1000.0;
                double d = Math.max(0, rx - lastRx) * 8 / dt / 1e6;
                double u = Math.max(0, tx - lastTx) * 8 / dt / 1e6;
                tvDown.setText(String.format(Locale.US, "↓ %.2f Mbps  (%.0f KB/s)", d, d * 125));
                tvUp.setText(String.format(Locale.US, "↑ %.2f Mbps  (%.0f KB/s)", u, u * 125));
                graph.push((float) d, (float) u);
            }
            lastRx = rx; lastTx = tx; lastT = now;
            if (++tickCount % 5 == 0) { refreshSignal(); measurePing(); }
            handler.postDelayed(this, 1000);
        }
    };

    void refreshSignal() {
        NetInfo.readAsync(this, n -> {
            String s = "Type: " + n.type + "\nOperator: " + n.operator + "\nBand: " + n.band
                    + "\nRSRP: " + n.rsrp + "\nRSRQ: " + n.rsrq + "\nSINR: " + n.sinr
                    + "\n" + n.ca + "\nDNS: " + n.dnsServers
                    + (n.wifi.isEmpty() ? "" : "\n" + n.wifi)
                    + (n.permStatus.isEmpty() ? "" : "\n" + n.permStatus);
            tvNet.setText(s);
            tvSignal.setText(s);
        });
    }

    void runDnsTest() {
        tvDns.setText("Testing DNS resolvers (real UDP query)…");
        new Thread(() -> {
            List<NetInfo.DnsResult> rs = NetInfo.dnsTest();
            StringBuilder sb = new StringBuilder();
            NetInfo.DnsResult best = null;
            for (NetInfo.DnsResult d : rs) {
                sb.append(d.name).append(" (").append(d.host).append("): ")
                  .append(d.ms < 0 ? "unreachable" : String.format(Locale.US, "%.0f ms", d.ms)).append("\n");
                if (d.ms >= 0 && (best == null || d.ms < best.ms)) best = d;
            }
            if (best != null) {
                sb.append("Fastest: ").append(best.name);
                prefs.edit().putString("dns_best_host", best.host).putString("dns_best_name", best.name).apply();
            }
            String shown = sb.toString();
            log("DNS test: " + shown.replace('\n', ' '));
            handler.post(() -> tvDns.setText(shown));
        }).start();
    }

    void applyFastestDns() {
        String host = prefs.getString("dns_best_host", null);
        if (host == null) { Toast.makeText(this, "Age DNS TEST chap dao", Toast.LENGTH_LONG).show(); runDnsTest(); return; }
        String dot = host.equals("1.1.1.1") ? "one.one.one.one"
                : host.equals("8.8.8.8") ? "dns.google"
                : host.equals("9.9.9.9") ? "dns.quad9.net" : "dns.adguard-dns.com";
        new Thread(() -> {
            for (String l : RootEngine.applyPrivateDns(this, dot)) log(l);
            handler.post(() -> Toast.makeText(this, "Private DNS: " + dot, Toast.LENGTH_LONG).show());
        }).start();
    }

    void measurePing() {
        new Thread(() -> {
            NetInfo.Ping p = NetInfo.ping(pingHost(), 5);
            String s = p.avg < 0 ? "Ping: unreachable (100% loss) [" + pingName() + "]"
                    : String.format(Locale.US, "Ping: %.0f ms   Jitter: %.0f ms   Loss: %.0f%%  [%s]", p.avg, p.jitter, p.loss, pingName());
            handler.post(() -> tvPing.setText(s));
        }).start();
    }

    void refreshTcp() {
        tvTcp.setText("Reading kernel…");
        new Thread(() -> {
            String d = RootEngine.diagnostics();
            handler.post(() -> tvTcp.setText(d));
        }).start();
    }

    void toggleBoost() {
        boolean active = prefs.getBoolean("boost_active", false);
        btnBoost.setEnabled(false);
        tvBoostStatus.setText(active ? "Restoring…" : "Boosting… (root permission may be asked)");
        new Thread(() -> {
            NetInfo.Ping before = NetInfo.ping(pingHost(), 5);
            log(String.format(Locale.US, "Ping BEFORE %s: %.0f ms", active ? "restore" : "boost", before.avg));
            List<String> lines = active ? RootEngine.restore(this) : RootEngine.applyBoost(this);
            NetInfo.Ping after = NetInfo.ping(pingHost(), 5);
            log(String.format(Locale.US, "Ping AFTER: %.0f ms (same server %s - compare honestly)", after.avg, pingName()));
            for (String l : lines) log(l);
            handler.post(() -> {
                boolean now = prefs.getBoolean("boost_active", false);
                btnBoost.setEnabled(true);
                btnBoost.setText(now ? "■ STOP BOOST / RESTORE" : "▶ START BOOST");
                tvBoostStatus.setText(now ? "Boost: ACTIVE (verified)" : "Boost: OFF");
                refreshTcp();
                Toast.makeText(this, lines.isEmpty() ? "" : lines.get(lines.size() - 1), Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    void runClearNet() {
        Toast.makeText(this, "Clear net check…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            List<String> lines = RootEngine.clearNet(this);
            for (String l : lines) log(l);
            handler.post(() -> Toast.makeText(this, lines.get(lines.size() - 1), Toast.LENGTH_LONG).show());
        }).start();
    }

    void toggleGameMode() {
        boolean on = prefs.getBoolean("game_mode", false) && prefs.getBoolean("boost_active", false);
        btnGame.setEnabled(false);
        tvBoostStatus.setText(on ? "Game mode off…" : "Game mode on… (DNS check + low-latency engine)");
        new Thread(() -> {
            List<String> lines = new ArrayList<>();
            if (on) {
                lines.addAll(RootEngine.restore(this));
                prefs.edit().putBoolean("game_mode", false).apply();
                handler.post(this::releaseWifiLock);
            } else {
                lines.addAll(RootEngine.clearNet(this));           // clear net first (fixes broken DNS)
                lines.addAll(RootEngine.applyBoost(this, true));   // low-latency profile, verified
                handler.post(this::acquireWifiLock);               // Wi-Fi low-latency lock while gaming
            }
            for (String l : lines) log(l);
            handler.post(() -> {
                boolean now = prefs.getBoolean("game_mode", false) && prefs.getBoolean("boost_active", false);
                btnGame.setEnabled(true);
                btnGame.setText(now ? "■ STOP GAME MODE" : "🎮 GAME MODE (low ping, clear net)");
                btnBoost.setText(prefs.getBoolean("boost_active", false) ? "■ STOP BOOST / RESTORE" : "▶ START BOOST");
                tvBoostStatus.setText(now ? "GAME MODE ACTIVE (verified)" : "Boost: OFF");
                measurePing(); refreshTcp();
            });
        }).start();
    }

    void acquireWifiLock() {
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wm != null && (wifiLock == null || !wifiLock.isHeld())) {
                wifiLock = wm.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "xeno-game");
                wifiLock.setReferenceCounted(false);
                wifiLock.acquire();
                log("Wi-Fi low-latency lock ON (game mode)");
            }
        } catch (Exception e) { log("Wi-Fi lock NOT SUPPORTED: " + e.getMessage()); }
    }
    void releaseWifiLock() {
        try { if (wifiLock != null && wifiLock.isHeld()) wifiLock.release(); } catch (Exception ignored) {}
    }

    void runRestore() {
        new Thread(() -> {
            List<String> lines = RootEngine.restore(this);
            for (String l : lines) log(l);
            handler.post(() -> {
                btnBoost.setText("▶ START BOOST");
                prefs.edit().putBoolean("game_mode", false).apply();
                releaseWifiLock();
                btnGame.setText("🎮 GAME MODE (low ping, clear net)");
                tvBoostStatus.setText("Boost: OFF (restored)");
                refreshTcp();
            });
        }).start();
    }

    void runSpeedTest() {
        tvTest.setText("Testing ping…");
        new Thread(() -> {
            try {
                NetInfo.Ping p = NetInfo.ping(pingHost(), 5);
                handler.post(() -> tvTest.setText(String.format(Locale.US,
                        "Ping %.0f ms  Jitter %.0f ms\nDownloading 25 MB from Cloudflare…", p.avg, p.jitter)));
                double down = downloadTest();
                handler.post(() -> tvTest.setText(String.format(Locale.US,
                        "Ping %.0f ms  Jitter %.0f ms\nDownload: %.2f Mbps\nUploading 5 MB…", p.avg, p.jitter, down)));
                double up = uploadTest();
                String result = String.format(Locale.US, "↓ %.2f Mbps   ↑ %.2f Mbps   Ping %.0f ms   Jitter %.0f ms",
                        down, up, p.avg, p.jitter);
                String stamp = new SimpleDateFormat("dd MMM HH:mm", Locale.US).format(new Date());
                String hist = stamp + "  " + result + "\n" + prefs.getString("test_history", "");
                if (hist.length() > 2000) hist = hist.substring(0, 2000);
                prefs.edit().putString("test_history", hist).apply();
                log("Speed test: " + result);
                final String h = hist;
                handler.post(() -> { tvTest.setText(result); tvHistory.setText(h); });
            } catch (Exception e) {
                handler.post(() -> tvTest.setText("Speed test failed: " + e.getMessage()));
            }
        }).start();
    }

    double downloadTest() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("https://speed.cloudflare.com/__down?bytes=25000000").openConnection();
        c.setConnectTimeout(10000); c.setReadTimeout(60000);
        long t0 = System.nanoTime(), total = 0;
        try (InputStream in = c.getInputStream()) {
            byte[] buf = new byte[65536]; int r;
            while ((r = in.read(buf)) > 0) total += r;
        }
        double sec = (System.nanoTime() - t0) / 1e9;
        return total * 8 / sec / 1e6;
    }

    double uploadTest() throws Exception {
        byte[] data = new byte[5_000_000];
        HttpURLConnection c = (HttpURLConnection) new URL("https://speed.cloudflare.com/__up").openConnection();
        c.setDoOutput(true); c.setRequestMethod("POST");
        c.setConnectTimeout(10000); c.setReadTimeout(60000);
        c.setFixedLengthStreamingMode(data.length);
        long t0 = System.nanoTime();
        try (OutputStream out = c.getOutputStream()) { out.write(data); }
        int code = c.getResponseCode();
        double sec = (System.nanoTime() - t0) / 1e9;
        if (code >= 400) throw new Exception("upload HTTP " + code);
        return data.length * 8 / sec / 1e6;
    }

    /** Auto engine: react to network changes, re-measure, re-apply verified boost once if it drifted. */
    void registerAutoEngine() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        netCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network n) {
                log("Network available - auto diagnostics");
                handler.post(() -> { refreshSignal(); measurePing(); });
                if (prefs.getBoolean("boost_active", false)) {
                    new Thread(() -> {
                        String cur = RootEngine.sysctl("net.ipv4.tcp_congestion_control");
                        String avail = RootEngine.sysctl("net.ipv4.tcp_available_congestion_control");
                        String want = avail.contains("bbr") ? "bbr" : "cubic";
                        if (!want.equals(cur)) {
                            log("Boost drifted (" + cur + ") - re-applying verified settings once");
                            for (String l : RootEngine.applyBoost(MainActivity.this)) log(l);
                        }
                    }).start();
                }
            }
            @Override public void onLost(Network n) { log("Network lost"); }
        };
        cm.registerDefaultNetworkCallback(netCallback);
    }

    synchronized void log(String s) {
        String stamp = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String all = stamp + "  " + s + "\n" + prefs.getString("logs", "");
        if (all.length() > 8000) all = all.substring(0, 8000);
        prefs.edit().putString("logs", all).apply();
        final String shown = all;
        if (tvLogs != null) handler.post(() -> tvLogs.setText(shown));
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(tick);
        releaseWifiLock();
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (netCallback != null) cm.unregisterNetworkCallback(netCallback);
        } catch (Exception ignored) {}
        super.onDestroy();
    }
}
