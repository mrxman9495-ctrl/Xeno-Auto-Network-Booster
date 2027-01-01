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
import android.telephony.ServiceState;
import android.telephony.TelephonyManager;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

/** Real system API readings only. Missing data is reported as NOT SUPPORTED / permission needed. */
public class NetInfo {
    public String type = "Unknown", operator = "NOT SUPPORTED", band = "NOT SUPPORTED";
    public String rsrp = "NOT SUPPORTED", rsrq = "NOT SUPPORTED", sinr = "NOT SUPPORTED";
    public String ca = "NOT SUPPORTED", wifi = "";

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
                try {
                    List<CellInfo> cells = tm.getAllCellInfo();
                    if (cells != null) for (CellInfo c : cells) {
                        if (!c.isRegistered()) continue;
                        if (c instanceof CellInfoLte) {
                            CellSignalStrengthLte s = ((CellInfoLte) c).getCellSignalStrength();
                            CellIdentityLte id = ((CellInfoLte) c).getCellIdentity();
                            n.rsrp = s.getRsrp() + " dBm";
                            n.rsrq = s.getRsrq() + " dB";
                            if (Build.VERSION.SDK_INT >= 26) n.sinr = s.getRssnr() + " dB";
                            if (Build.VERSION.SDK_INT >= 30 && id.getBands().length > 0) n.band = "LTE Band " + id.getBands()[0];
                        } else if (c instanceof CellInfoNr) {
                            CellSignalStrengthNr s = (CellSignalStrengthNr) ((CellInfoNr) c).getCellSignalStrength();
                            CellIdentityNr id = (CellIdentityNr) ((CellInfoNr) c).getCellIdentity();
                            n.rsrp = s.getSsRsrp() + " dBm (NR)";
                            n.rsrq = s.getSsRsrq() + " dB (NR)";
                            n.sinr = s.getSsSinr() + " dB (NR)";
                            if (id.getBands().length > 0) n.band = "NR Band n" + id.getBands()[0];
                        }
                    }
                } catch (SecurityException e) {
                    n.rsrp = n.rsrq = n.sinr = n.band = "Location permission needed";
                }
            }
        } catch (Exception ignored) {}
        return n;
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
}
