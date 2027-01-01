package com.xeno.networkbooster;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellInfo;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.Manifest;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.LinkProperties;
import android.os.Handler;
import android.os.Looper;
import android.telephony.ServiceState;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import java.net.InetAddress;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

/** Real system API readings only. Missing data is reported as NOT SUPPORTED / permission needed. */
public class NetInfo {
    public String type = "Unknown", operator = "NOT SUPPORTED", band = "NOT SUPPORTED";
    public String rsrp = "NOT SUPPORTED", rsrq = "NOT SUPPORTED", sinr = "NOT SUPPORTED";
    public String ca = "NOT SUPPORTED", wifi = "";
    public String permStatus = "", dnsServers = "NOT SUPPORTED";
    public boolean signalMissing = true;

    public static NetInfo read(Context ctx) {
        NetInfo n = new NetInfo();
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network net = cm.getActiveNetwork();
            NetworkCapabilities cap = net == null ? null : cm.getNetworkCapabilities(net);
            if (cap == null) n.type = "No connection";
            else if (cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) n.type = "Wi-Fi";
            else if (cap.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) n.type = "Mobile data";
            else if (cap.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) n.type = "Ethernet";
            else n.type = "Other";
            if (cap != null && cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
                if (wi != null) n.wifi = "SSID " + wi.getSSID() + "  RSSI " + wi.getRssi() + " dBm  Link " + wi.getLinkSpeed() + " Mbps";
            }
            if (net != null) {
                LinkProperties lp = cm.getLinkProperties(net);
                if (lp != null && !lp.getDnsServers().isEmpty()) {
                    StringBuilder ds = new StringBuilder();
                    for (InetAddress a : lp.getDnsServers()) {
                        if (ds.length() > 0) ds.append(", ");
                        ds.append(a.getHostAddress());
                    }
                    n.dnsServers = ds.toString();
                }
            }
        } catch (Exception ignored) {}

        try {
            TelephonyManager tm = (TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm != null) {
                String op = tm.getNetworkOperatorName();
                if (op != null && !op.isEmpty()) n.operator = op;
                int dt = tm.getDataNetworkType();
                if ("Mobile data".equals(n.type)) n.type = networkTypeName(dt);
                try {
                    ServiceState ss = tm.getServiceState();
                    if (ss != null && Build.VERSION.SDK_INT >= 28) {
                        int[] bw = ss.getCellBandwidths();
                        if (bw != null && bw.length > 1) n.ca = "Carrier Aggregation: " + bw.length + " carriers";
                        else if (bw != null && bw.length == 1) n.ca = "Single carrier (no CA)";
                    }
                } catch (Exception ignored) {}
                boolean locPerm = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
                boolean phonePerm = ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
                boolean locOn = true;
                try {
                    LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
                    if (lm != null && Build.VERSION.SDK_INT >= 28) locOn = lm.isLocationEnabled();
                } catch (Exception ignored) {}
                n.permStatus = "Permission: location " + (locPerm ? "OK" : "MISSING")
                        + ", phone " + (phonePerm ? "OK" : "MISSING")
                        + ", GPS/location switch " + (locOn ? "ON" : "OFF - turn it ON for band/RSRP");
                if (!locPerm || !phonePerm) {
                    n.rsrp = n.rsrq = n.sinr = n.band = "Permission needed - tap GRANT below";
                } else if (!locOn) {
                    n.rsrp = n.rsrq = n.sinr = n.band = "Location switch OFF - turn ON GPS";
                }
                try {
                    List<CellInfo> cells = tm.getAllCellInfo();
                    if (cells != null) for (CellInfo c : cells) applyCell(n, c);
                } catch (SecurityException e) {
                    n.rsrp = n.rsrq = n.sinr = n.band = "Permission needed - tap GRANT below";
                }
                // Fallback: SignalStrength often works when getAllCellInfo returns empty (Samsung).
                if (n.signalMissing) {
                    try {
                        SignalStrength ss2 = tm.getSignalStrength();
                        if (ss2 != null && Build.VERSION.SDK_INT >= 29) {
                            for (android.telephony.CellSignalStrength cs : ss2.getCellSignalStrengths()) {
                                if (cs instanceof CellSignalStrengthLte) {
                                    CellSignalStrengthLte s = (CellSignalStrengthLte) cs;
                                    if (valid(s.getRsrp())) { n.rsrp = s.getRsrp() + " dBm"; n.signalMissing = false; }
                                    if (valid(s.getRsrq())) n.rsrq = s.getRsrq() + " dB";
                                    if (valid(s.getRssnr())) n.sinr = s.getRssnr() + " dB";
                                } else if (cs instanceof CellSignalStrengthNr) {
                                    CellSignalStrengthNr s = (CellSignalStrengthNr) cs;
                                    if (valid(s.getSsRsrp())) { n.rsrp = s.getSsRsrp() + " dBm (NR)"; n.signalMissing = false; }
                                    if (valid(s.getSsRsrq())) n.rsrq = s.getSsRsrq() + " dB (NR)";
                                    if (valid(s.getSsSinr())) n.sinr = s.getSsSinr() + " dB (NR)";
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                }
                if (n.signalMissing && locPerm && phonePerm && locOn)
                    n.rsrp = "NOT SUPPORTED by phone API (empty cell list)";
            }
        } catch (Exception ignored) {}
        return n;
    }

    static boolean valid(int v) { return v != Integer.MAX_VALUE && v != Integer.MIN_VALUE && v > -200 && v < 100; }

    static void applyCell(NetInfo n, CellInfo c) {
        if (c instanceof CellInfoLte) {
            CellSignalStrengthLte s = ((CellInfoLte) c).getCellSignalStrength();
            CellIdentityLte id = ((CellInfoLte) c).getCellIdentity();
            if (valid(s.getRsrp())) { n.rsrp = s.getRsrp() + " dBm"; n.signalMissing = false; }
            if (valid(s.getRsrq())) n.rsrq = s.getRsrq() + " dB";
            if (valid(s.getRssnr())) n.sinr = s.getRssnr() + " dB";
            if (Build.VERSION.SDK_INT >= 30 && id.getBands().length > 0) n.band = "LTE Band " + id.getBands()[0];
            else if (valid(id.getEarfcn())) n.band = "LTE Band " + lteBandFromEarfcn(id.getEarfcn()) + " (EARFCN " + id.getEarfcn() + ")";
        } else if (c instanceof CellInfoNr) {
            CellSignalStrengthNr s = (CellSignalStrengthNr) ((CellInfoNr) c).getCellSignalStrength();
            CellIdentityNr id = (CellIdentityNr) ((CellInfoNr) c).getCellIdentity();
            if (valid(s.getSsRsrp())) { n.rsrp = s.getSsRsrp() + " dBm (NR)"; n.signalMissing = false; }
            if (valid(s.getSsRsrq())) n.rsrq = s.getSsRsrq() + " dB (NR)";
            if (valid(s.getSsSinr())) n.sinr = s.getSsSinr() + " dB (NR)";
            if (id.getBands().length > 0) n.band = "NR Band n" + id.getBands()[0];
            else if (id.getNrarfcn() > 0 && id.getNrarfcn() != Integer.MAX_VALUE) n.band = "NR ARFCN " + id.getNrarfcn();
        }
    }

    /** Common LTE downlink EARFCN ranges (subset; unknown returns "?"). */
    static String lteBandFromEarfcn(int e) {
        int[][] r = {{0,599,1},{600,1199,2},{1200,1949,3},{1950,2399,4},{2400,2649,5},
            {2750,3449,7},{3450,3799,8},{3800,4149,9},{4150,4749,10},{4750,4949,11},
            {5010,5179,12},{5180,5279,13},{5280,5379,14},{5730,5849,17},{5850,5999,18},
            {6000,6149,19},{6150,6449,20},{6450,6599,21},{6600,7399,22},{7500,7699,23},
            {7700,8039,24},{8040,8689,25},{8690,9039,26},{9040,9209,27},{9210,9659,28},
            {9660,9769,29},{9770,9869,30},{9870,9919,31},{9920,10359,32},{36000,36199,33},
            {36200,36349,34},{36350,36949,35},{36950,37549,36},{37550,37749,37},
            {37750,38249,38},{38250,38649,39},{38650,39649,40},{39650,41589,41},
            {41590,43589,42},{43590,45589,43},{45590,46589,44},{46590,46789,45},
            {46790,54539,46},{54540,55239,47},{55240,56739,48},{56740,58239,49},
            {58240,59089,50},{59090,59139,51},{59140,60139,52},{60140,60254,65},
            {65536,66435,66},{66436,67335,67},{67336,67535,68},{67536,67835,69},
            {67836,68335,70},{68336,68935,71},{68936,68985,72},{68986,69035,73},
            {69036,69465,74},{69466,70315,75},{70316,70565,76},{70566,70645,85},
            {70646,71045,87},{71046,71145,88}};
        for (int[] x : r) if (e >= x[0] && e <= x[1]) return String.valueOf(x[2]);
        return "?";
    }

    /** Async fresh cell scan (requestCellInfoUpdate) merged over a normal read. */
    public static void readAsync(Context ctx, Consumer<NetInfo> cb) {
        NetInfo base = read(ctx);
        try {
            TelephonyManager tm = (TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm == null || Build.VERSION.SDK_INT < 29) { cb.accept(base); return; }
            Executor ex = r -> new Handler(Looper.getMainLooper()).post(r);
            tm.requestCellInfoUpdate(ex, new TelephonyManager.CellInfoCallback() {
                @Override public void onCellInfo(List<CellInfo> cells) {
                    if (cells != null) for (CellInfo c : cells) if (c.isRegistered()) applyCell(base, c);
                    cb.accept(base);
                }
                @Override public void onError(int code, Throwable detail) { cb.accept(base); }
            });
        } catch (Exception e) { cb.accept(base); }
    }

    static String networkTypeName(int t) {
        switch (t) {
            case TelephonyManager.NETWORK_TYPE_NR: return "5G NR";
            case TelephonyManager.NETWORK_TYPE_LTE: return "4G LTE";
            case TelephonyManager.NETWORK_TYPE_HSPAP:
            case TelephonyManager.NETWORK_TYPE_HSPA:
            case TelephonyManager.NETWORK_TYPE_UMTS: return "3G";
            case TelephonyManager.NETWORK_TYPE_EDGE:
            case TelephonyManager.NETWORK_TYPE_GPRS: return "2G";
            default: return "Mobile data (type " + t + ")";
        }
    }

    public static class Ping { public double avg = -1, jitter = -1, loss = 100; }

    /** TCP connect timing to host:53 - real latency, jitter and loss. */
    public static Ping ping(String host, int tries) {
        Ping p = new Ping();
        List<Double> times = new ArrayList<>();
        for (int i = 0; i < tries; i++) {
            long t0 = System.nanoTime();
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(host, 53), 2000);
                times.add((System.nanoTime() - t0) / 1e6);
            } catch (Exception ignored) {}
        }
        p.loss = tries == 0 ? 100 : 100.0 * (tries - times.size()) / tries;
        if (!times.isEmpty()) {
            double sum = 0; for (double d : times) sum += d;
            p.avg = sum / times.size();
            double var = 0; for (double d : times) var += Math.abs(d - p.avg);
            p.jitter = var / times.size();
        }
        return p;
    }

    public static class DnsResult {
        public String name, host; public double ms = -1;
        DnsResult(String n, String h) { name = n; host = h; }
    }

    /** Real DNS-over-UDP query timing (A record for example.com) per resolver. */
    public static List<DnsResult> dnsTest() {
        String[][] servers = {{"Cloudflare", "1.1.1.1"}, {"Google", "8.8.8.8"},
                {"Quad9", "9.9.9.9"}, {"AdGuard", "94.140.14.14"}};
        List<DnsResult> out = new ArrayList<>();
        for (String[] s : servers) {
            DnsResult d = new DnsResult(s[0], s[1]);
            double best = -1;
            for (int i = 0; i < 3; i++) {
                long t0 = System.nanoTime();
                try {
                    byte[] q = buildDnsQuery();
                    try (java.net.DatagramSocket sock = new java.net.DatagramSocket()) {
                        sock.setSoTimeout(2000);
                        sock.send(new java.net.DatagramPacket(q, q.length, InetAddress.getByName(s[1]), 53));
                        byte[] buf = new byte[512];
                        sock.receive(new java.net.DatagramPacket(buf, buf.length));
                    }
                    double ms = (System.nanoTime() - t0) / 1e6;
                    if (best < 0 || ms < best) best = ms;
                } catch (Exception ignored) {}
            }
            d.ms = best;
            out.add(d);
        }
        return out;
    }

    static byte[] buildDnsQuery() {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        o.write(0x12); o.write(0x34); o.write(0x01); o.write(0x00);
        o.write(0); o.write(1); o.write(0); o.write(0); o.write(0); o.write(0); o.write(0); o.write(0);
        for (String part : "example.com".split("\\.")) {
            o.write(part.length());
            for (char c : part.toCharArray()) o.write(c);
        }
        o.write(0); o.write(0); o.write(1); o.write(0); o.write(1);
        return o.toByteArray();
    }
}
