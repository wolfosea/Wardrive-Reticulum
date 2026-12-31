export const MAX_BATCH = 200;
export const MAX_PER_DAY = 20_000;
export const MAX_TOTAL = 500_000;
export const MAX_NODES = 500;
export const NODES_PER_REPLY = 100;
export const MAX_ANSWERS = 4;

/** The believable node addresses in a list: 32 hex characters each. */
export const cleanNodes = (list) =>
  Array.isArray(list) ? [...new Set(list.filter((h) => typeof h === "string" && /^[0-9a-f]{32}$/.test(h)))] : [];
const RESULTS = new Set(["rf", "net", "rx", "none"]);

export const cleanName = (v) => String(v || "").replace(/[^\p{L}\p{N} _.-]/gu, "").trim().slice(0, 24);

// Signal figures come from phones and unsigned radio replies, so anything odd is left out, not trusted.
const rssi = (v) => (Number.isInteger(v) && v >= -200 && v <= 50 ? v : null);
const snr = (v) => (Number.isFinite(v) && v >= -50 && v <= 50 ? v : null);
const signals = (o) => ({ ulRssi: rssi(o.ulRssi), ulSnr: snr(o.ulSnr), dlRssi: rssi(o.dlRssi), dlSnr: snr(o.dlSnr) });
const shortId = (v) => (typeof v === "string" && /^[0-9a-f]{8}$/.test(v) ? v : "");

/** The radios that answered one ping, as stored: a short JSON list, or null. */
function cleanAnswers(list) {
  if (!Array.isArray(list)) return null;
  const out = list.slice(0, MAX_ANSWERS).filter((a) => a && typeof a === "object").map((a) => ({ node: shortId(a.node), ...signals(a) }))
    .filter((a) => a.node || a.ulRssi != null || a.ulSnr != null || a.dlRssi != null || a.dlSnr != null);
  return out.length ? JSON.stringify(out) : null;
}

/** Returns a clean row, or null when the point is not believable. */
export function clean(p, now) {
  if (!p || typeof p !== "object") return null;
  const { id, lat, lon, t, result, rtt } = p;
  if (typeof id !== "string" || !/^[A-Za-z0-9_.:-]{1,64}$/.test(id)) return null;
  if (!Number.isFinite(lat) || Math.abs(lat) > 90 || !Number.isFinite(lon) || Math.abs(lon) > 180) return null;
  if (!Number.isInteger(t) || t > now + 10 * 60_000 || t < now - 30 * 86_400_000) return null;
  if (!RESULTS.has(result)) return null;
  return {
    id, lat, lon, t, result,
    who: cleanName(p.who) || "anon",
    node: shortId(p.node),
    rtt: Number.isInteger(rtt) && rtt >= 0 && rtt < 600_000 ? rtt : null,
    ...signals(p),
    answers: cleanAnswers(p.answers),
  };
}

/**
 * rmap.world's list cut down to what a map needs: [lat, lon, name, radio, kind, info, addresses, last heard,
 * hops from rmap.world, times announced, announces an hour,
 * standalone]. Standalone means repeater firmware with no internet link of its own.
 * Addresses are kept for radios only, so the app has something to ping nearby. Hosts, network names
 * and keys are left behind.
 */
export function rmapNodes(data) {
  const out = [];
  const count = (v) => (Number.isFinite(v) && v >= 0 ? Math.round(v * 1000) / 1000 : null);
  for (const n of Array.isArray(data?.nodes) ? data.nodes : []) {
    if (n?.lat == null || n.lon == null) continue;
    const lat = Number(n.lat), lon = Number(n.lon);
    if (!Number.isFinite(lat) || !Number.isFinite(lon) || (lat === 0 && lon === 0)) continue;
    if (Math.abs(lat) > 90 || Math.abs(lon) > 180) continue;
    const kind = String(n.node_type || n.iface_type || "").replace(/[^A-Za-z0-9_ -]/g, "").slice(0, 24);
    const name = String(n.display_name || "").replace(/[<>\u0000-\u001f]/g, "").slice(0, 40);
    const radio = /rnode|lora|kiss|tnc|radio|vhf|uhf/i.test(kind + " " + (n.iface_type || "")) ? 1 : 0;
    // Radio settings and when it was last heard, as short lines for the detail box.
    const text = (v) => (typeof v === "string" || Number.isFinite(v) ? String(v).replace(/[^A-Za-z0-9 .:\/-]/g, "").slice(0, 24) : "");
    const info = [
      ["Frequency ", n.frequency], ["Bandwidth ", n.bandwidth], ["Spreading factor ", n.spreading_factor],
      ["Coding rate 4/", n.coding_rate], ["Altitude (m) ", n.altitude], ["Last heard ", String(n.last_seen || "").slice(0, 10)],
    ].filter(([, v]) => text(v)).map(([label, v]) => label + text(v));
    if (n.transport_enabled === true) info.push("Transport node (repeats)");
    // The listed destination, and the identity of the transport node behind it.
    const address = (v) => (/^[0-9a-f]{32}$/.test(v) ? v : "");
    const addresses = radio ? [address(n.hash), address(n.transport_id)] : [];
    out.push([Math.round(lat * 1e5) / 1e5, Math.round(lon * 1e5) / 1e5, name, radio, kind, info, addresses, Number(n.last_seen_ts) || 0,
      count(n.hops), count(n.announce_count), count(n.announce_rate),
      radio && n.transport_software === "Rrptr" ? 1 : 0]);
    if (out.length >= 6000) break;
  }
  return out;
}
