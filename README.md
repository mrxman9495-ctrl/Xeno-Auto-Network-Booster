# XENO AUTO NETWORK BOOSTER v1.2
Developer: XENO Technology. Package: com.xeno.networkbooster. Min SDK 30, compile/target SDK 35 (SDK 37 is not available in the CI image yet).

## What is real
- Live download/upload speed + graph from TrafficStats (real traffic, updates every second).
- Ping/jitter/loss from real TCP connect timing to 1.1.1.1:53.
- Network type, operator, LTE/NR band, RSRP/RSRQ/SINR, carrier aggregation from Android telephony APIs. Anything the phone/permission does not expose shows NOT SUPPORTED or "Location permission needed".
- Speed test: real 25 MB download + 5 MB upload against Cloudflare speed endpoints, with history. Kept separate from live traffic speed.
- Root boost (KernelSU/su): backs up original sysctl values, applies only supported settings (BBR if the kernel lists it, else CUBIC; TCP window scaling; tcp_rmem/tcp_wmem), verifies each by reading it back, and rolls everything back if any step fails.
- STOP BOOST / RESTORE returns the exact backed-up values.
- Auto engine: reacts to network changes, re-measures, re-applies the verified boost once if it drifted.
- Optional boot auto-start (Settings) re-applies only a previously approved boost. Optional foreground live-speed notification.

## What it never does
No modem firmware, NV item, IMEI or undocumented radio changes. No forced LTE band locking. No fake commands or fake success - unsupported features say NOT SUPPORTED. DNS: real UDP resolver test (Cloudflare/Google/Quad9/AdGuard); applying fastest Private DNS is a separate root button, backed up, read-back verified, restorable.

## Install
Download the APK artifact from GitHub Actions, install it, grant phone/location/notification permissions for signal data, tap START BOOST and approve the KernelSU root prompt.

Note: TCP sysctl tuning helps throughput/latency behaviour on some networks; it cannot create signal or bandwidth that is not there. Restore is always available.

## v1.1 engine
- Signal fix: permission + GPS-switch status, GRANT button, location settings shortcut, async requestCellInfoUpdate, SignalStrength fallback, EARFCN-to-band mapping, unavailable-value filtering.
- TCP engine: BBR/CUBIC + fq qdisc (when supported), window scaling, buffers, Fast Open, slow-start-after-idle off, MTU probing, SACK, timestamps, rmem/wmem max - only kernel-exposed keys, each read-back VERIFIED, rollback on failure.
- Ping server choice (Cloudflare/Google/Quad9/AdGuard); before/after ping logged around boost on the same server.
- Honest limit: tuning cannot create signal/tower bandwidth; judge by before/after speed test on the same server/network.

## v1.2 engine (clear net + game mode)
- GAME MODE: clear-net check first, then low-latency profile (BBR/fq when supported, tcp_notsent_lowat 65536 to cap queued unsent data and reduce ping spikes, smaller buffers, Fast Open, MTU probing) - verified read-back, rollback on failure. Wi-Fi low-latency lock while game mode is on.
- CLEAR NET: real DNS resolution check (one.one.one.one, google.com); if resolution is broken it restores Private DNS to Automatic (root, verified) and re-checks - fixes "Failed to retrieve server config" from a broken/off DNS.
- DNS AUTOMATIC button: Private DNS back to Automatic, bad hostname cleared, original backed up first.
- Extra engine keys when kernel exposes them: tcp_notsent_lowat, netdev_max_backlog, somaxconn (optional, never force).
- Honest limit unchanged: no app can create signal/tower bandwidth; weak signal still means high ping.
