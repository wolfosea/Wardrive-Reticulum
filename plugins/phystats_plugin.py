# Sideband service plugin: per-packet RSSI/SNR for the Android RNode interface.
#
# Reticulum caches the RSSI, SNR and link quality of every received packet (keyed by packet hash, and
# served to shared-instance clients over the RPC port) only for interfaces whose `reports_phy_stats`
# attribute is True. The desktop RNodeInterface sets it. Sideband's Android RNodeInterface (the BLE/USB
# one) keeps the very same `r_stat_rssi` / `r_stat_snr` / `r_stat_q` values current for every packet
# but never sets the flag, so nothing is cached and clients such as the wardrive app get no downlink.
#
# This plugin sets the flag on RNode-style interfaces that lack it. Nothing is patched or rebuilt, and
# disabling the plugin (and restarting Sideband) puts everything back as it was.
#
# Install: copy this file to a directory on the phone, then in Sideband open Plugins, enable service
# plugins, choose that directory, and restart Sideband (plugins are loaded when it starts).

import time
import threading

import RNS

CHECK_INTERVAL = 5   # seconds; also re-applies the flag if an interface object is recreated (reconnects)


def enable_phy_stats(interfaces):
    """Set reports_phy_stats on RNode-style interfaces that lack it; return the interfaces it changed."""
    changed = []
    for iface in list(interfaces):
        try:
            if "RNode" not in type(iface).__name__:
                continue
            if getattr(iface, "reports_phy_stats", False):
                continue
            iface.reports_phy_stats = True
            changed.append(iface)
        except Exception:
            continue
    return changed


class PhyStatsPlugin(SidebandServicePlugin):
    service_name = "phystats"

    def service_jobs(self):
        while self.should_run:
            try:
                for iface in enable_phy_stats(RNS.Transport.interfaces):
                    RNS.log(f"[phystats] per-packet RSSI/SNR reporting enabled on {iface}", RNS.LOG_NOTICE)
            except Exception as e:
                RNS.log(f"[phystats] error: {e}", RNS.LOG_ERROR)
            time.sleep(CHECK_INTERVAL)

    def start(self):
        self.should_run = True
        self.service_thread = threading.Thread(target=self.service_jobs, daemon=True)
        self.service_thread.start()
        RNS.log("[phystats] started", RNS.LOG_NOTICE)
        super().start()

    def stop(self):
        self.should_run = False
        super().stop()


plugin_class = PhyStatsPlugin
