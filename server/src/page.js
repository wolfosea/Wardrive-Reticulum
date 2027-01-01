export const PAGE = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<title>Warrigal Reticulum Map</title>
<link rel="icon" type="image/png" href="https://raw.githubusercontent.com/wolfosea/Wardrive-Reticulum/main/docs/warrigal-head.png">
<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Jost:wght@500&display=swap">
<link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.css" integrity="sha384-sHL9NAb7lN7rfvG5lfHpm643Xkcjzp4jFvuavGOndn6pjVqS6ny56CAt3nsEVT4H" crossorigin="">
<script src="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.js" integrity="sha384-cxOPjt7s7Iz04uaHJceBmS+qpjv2JkIHNVcuOrM+YHwZOmJGBXI00mdUXEq65HTH" crossorigin=""></script>
<style>
  :root{--bg:#000000;--panel:#1c170873;--raise:#2b240c59;--line:#3d3210;--text:#f2e8dc;--muted:#cfc5a4;--accent:#c29a52}
  *{box-sizing:border-box}
  html,body{height:100%;margin:0;background:var(--bg);color:var(--text);font:14px system-ui,sans-serif}
  #map{position:absolute;inset:0;background:var(--bg)}
  .dark .leaflet-tile-pane{filter:invert(1) hue-rotate(180deg) brightness(.9) contrast(.9) sepia(.3)}
  .card{position:absolute;z-index:1000;background:var(--panel);-webkit-backdrop-filter:blur(3px);backdrop-filter:blur(3px);border:1px solid var(--line);border-radius:12px;box-shadow:0 4px 18px #0008}
  #top{left:8px;right:8px;top:8px;max-width:420px;padding:8px}
  #top b{display:flex;align-items:center;gap:10px;margin:0 2px 8px;color:var(--accent);font:500 13px Jost,system-ui,sans-serif;letter-spacing:.14em;text-transform:uppercase}
  #top b img{border-radius:9px}
  input,select,button{font:inherit;color:var(--text);background:var(--raise);border:1px solid var(--line);border-radius:8px;padding:8px}
  button{cursor:pointer}
  input[type=checkbox],input[type=range]{accent-color:var(--accent)}
  #find{display:flex;gap:6px}
  #find input{flex:1;min-width:0;font-size:16px}
  #hits button{display:block;width:100%;text-align:left;margin-top:6px}
  #panel{left:8px;right:8px;bottom:24px;max-width:420px;padding:10px;max-height:55%;overflow:auto}
  #toggle{width:100%;display:flex;justify-content:space-between}
  #body{margin-top:8px}
  .closed #body{display:none}
  .types{display:grid;grid-template-columns:1fr 1fr;gap:6px}
  .types button{display:flex;align-items:center;gap:8px;text-align:left}
  .types button.off{opacity:.4}
  .types em{margin-left:auto;font-style:normal;color:var(--muted)}
  i{flex:none;width:14px;height:14px;border-radius:4px}
  .row{display:flex;gap:6px;margin-top:8px;flex-wrap:wrap}
  .row>*{flex:1}
  .stats{display:grid;grid-template-columns:repeat(4,1fr);text-align:center;margin-top:8px;color:var(--muted);font-size:12px}
  .stats strong{display:block;color:var(--text);font-size:17px}
  #status,#clean{display:block;margin-top:8px;color:var(--muted);font-size:12px}
  .leaflet-popup-content-wrapper,.leaflet-popup-tip{background:#1c1708d9;color:var(--text);border:1px solid var(--line)}
  .leaflet-control-zoom{display:none}
  .pulse{pointer-events:none}
  .pulse circle,.pulse path{fill:none;stroke:#a855f7;stroke-width:1.3;animation:wave 2.6s ease-out both}
  .pulse.far circle,.pulse.far path{stroke:#6b21a8;stroke-width:2}
  .pulse circle+circle{animation-delay:.35s}
  .pulse circle+circle+circle{animation-delay:.7s}
  #mute{right:8px;top:128px}
  .group i{position:absolute;left:9px;top:9px;width:14px;height:14px;border-radius:50%}
  .kinds{display:flex;flex-wrap:wrap;gap:4px 10px;margin-top:6px;color:var(--muted);font-size:12px}
  .kinds i{display:inline-block;width:10px;height:10px;border-radius:50%;margin-right:4px}
  .popping #top,.popping #panel{visibility:hidden}
  .heat{position:absolute;pointer-events:none;opacity:.5}
  #groupkey div{display:flex;gap:6px;align-items:center;margin-top:4px;color:var(--muted);font-size:12px}
  #groupkey i{width:10px;height:10px;border-radius:50%}
  @keyframes wave{from{transform:scale(.15);opacity:1}to{transform:scale(1);opacity:0}}
  #feed button{display:block;width:100%;text-align:left;margin-top:6px}
</style>
</head>
<body class="dark">
<div id="map"></div>
<button id="mute" class="card">&#128263; Muted</button>
<div id="top" class="card">
  <b><img src="https://raw.githubusercontent.com/wolfosea/Wardrive-Reticulum/main/docs/warrigal-head.png" width="40" height="40" alt="">Warrigal Reticulum Map</b>
  <form id="find"><input id="q" type="search" placeholder="Search a town or address" aria-label="Search for a location"><button>Search</button></form>
  <div id="hits"></div>
</div>
<div id="panel" class="card">
  <button id="toggle"><span>Coverage key and filters</span><span>&#9662;</span></button>
  <div id="body">
    <div class="row" style="margin:0 0 8px"><label><input type="checkbox" id="pings" checked> Wardrive squares</label><label><input type="checkbox" id="heat" checked> Heat map</label></div>
    <div class="row" style="margin:0 0 8px"><label style="display:flex;align-items:center;gap:8px">Heat intensity <input type="range" id="heatlevel" min="25" max="250" step="5" value="100" style="flex:1;min-width:0;padding:0"></label></div>
    <div class="types" id="types"></div>
    <div id="scale"></div>
    <div class="row">
      <select id="age" aria-label="Age"><option value="0">All time</option><option value="1">Last day</option><option value="90">Last 90 days</option><option value="30">Last 30 days</option><option value="7">Last 7 days</option></select>
      <select id="view" aria-label="View"><option value="300">Squares 300 m</option><option value="100">Squares 100 m</option><option value="1000">Squares 1 km</option><option value="0">Single pings</option></select>
    </div>
    <div class="row">
      <select id="paint" aria-label="Colour by"><option value="">Colour by result</option><option value="ulRssi">Uplink signal</option><option value="dlRssi">Downlink signal</option></select>
      <select id="base" aria-label="Map style"><option value="dark">Dark</option><option value="std">Standard</option><option value="topo">Topographic</option><option value="sat">Satellite</option></select>
      <button id="me">My location</button>
    </div>
    <div class="row"><select id="node" aria-label="Repeater"><option value="">All repeaters</option></select></div>
    <div class="row"><label>Fill <input type="range" id="alpha" min="5" max="80" value="30" style="padding:0;vertical-align:middle"></label><label><input type="checkbox" id="edges" checked> Outlines</label></div>
    <div class="row"><button id="fit">Show all pings</button><button id="copy">Copy link to this view</button></div>
    <div class="row"><label><input type="checkbox" id="rmap" checked> Reticulum nodes from <a href="https://rmap.world/" target="_blank" rel="noopener">rmap.world</a></label></div>
<div class="kinds">Node dots:<span><i style="background:#f97316"></i>Standalone repeater</span><span><i style="background:#fde047"></i>Other radio</span><span><i style="background:#a5e8ff"></i>Backbone</span><span><i style="background:#22c55e"></i>Other</span><span><i style="background:#fff"></i>Propagation</span><span>Rings: more types there, tap</span></div>
    <div class="row"><label><input type="checkbox" id="groups"> Radio groups</label></div>
    <small id="clean">Heat compares announcing among nodes on screen: blue quietest, red busiest, and close nodes add together. It is not radio coverage.</small>
    <div id="groupkey"></div>
    <div class="row"><label><input type="checkbox" id="live" checked> Activity rings</label><button id="replay">Replay last hour</button></div>
    <small id="clean">Pulses are nodes rmap.world has just heard, by radio or internet.</small>
    <div id="feed"></div>
    <div class="stats">
      <div><strong id="sPings">0</strong>pings</div><div><strong id="sRate">0%</strong>answered</div>
      <div><strong id="sCells">0</strong>squares</div><div><strong id="sNodes">0</strong>nodes</div>
    </div>
    <div id="status"></div>
    <a href="#" id="clean">Admin: remove points</a>
  </div>
</div>
<script>
// Best first: a square takes the colour of the best thing that happened in it.
const TYPES = [
  {id:"net", name:"RF + internet", color:"#00C000", about:"Answered over radio, and the internet side answered too"},
  {id:"rf", name:"RF link", color:"#FFD600", about:"A node answered over radio"},
  {id:"rx", name:"Heard only", color:"#9C27B0", about:"A radio was heard, but no ping was answered"},
  {id:"none", name:"No signal", color:"#D32F2F", about:"Nothing heard and no answer"}
];
const $ = id => document.getElementById(id);
const map = L.map("map", {renderer:L.canvas({tolerance:10})}).setView([-33.8688, 151.2093], 12);
const osm = "https://tile.openstreetmap.org/{z}/{x}/{y}.png";
const BASES = {
  dark: [osm, "&copy; OpenStreetMap contributors", 19],
  std: [osm, "&copy; OpenStreetMap contributors", 19],
  topo: ["https://tile.opentopomap.org/{z}/{x}/{y}.png", "&copy; OpenStreetMap contributors, SRTM, &copy; OpenTopoMap (CC-BY-SA)", 17],
  sat: ["https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}", "Imagery &copy; Esri, Maxar, Earthstar Geographics", 19]
};
let base;
function setBase(k) {
  if (base) base.remove();
  base = L.tileLayer(BASES[k][0], {attribution:BASES[k][1], maxNativeZoom:BASES[k][2], maxZoom:19}).addTo(map);
  document.body.classList.toggle("dark", k === "dark");
  $("base").value = k;
  try { localStorage.setItem("base", k); } catch (e) {}
}
let saved = "dark";
try { saved = localStorage.getItem("base") || "dark"; } catch (e) {}
setBase(BASES[saved] ? saved : "dark");
const layer = L.layerGroup().addTo(map);
const rnodes = L.layerGroup().addTo(map);
const hidden = new Set();
let points = [], after = 0, timer, fitted = false;

function line(el, text) { const d = document.createElement("div"); d.textContent = text; el.appendChild(d); }
// textContent, never innerHTML: names come from other people's phones.
function popup(title, lines) {
  const el = document.createElement("div");
  const b = document.createElement("b"); b.textContent = title; el.appendChild(b);
  lines.forEach(t => line(el, t));
  return el;
}
const typeOf = id => TYPES.find(t => t.id === id) || TYPES[3];

// Signal colouring: uplink in blues and downlink in oranges, so the two are never read as one scale.
const BINS = [[-90, "-90 dBm or better"], [-105, "-91 to -105"], [-115, "-106 to -115"], [-999, "below -115"]];
const RAMPS = {
  ulRssi: {title:"Uplink: how the repeater says it heard the phone (unverified)", colors:["#e3f2fd", "#64b5f6", "#1e88e5", "#0d47a1"]},
  dlRssi: {title:"Downlink: how the phone heard the answer", colors:["#fff3e0", "#ffb74d", "#fb8c00", "#bf360c"]}
};
const shade = (paint, v) => RAMPS[paint].colors[BINS.findIndex(b => v >= b[0])];
function drawScale(paint) {
  const box = $("scale");
  box.textContent = "";
  if (!paint) return;
  line(box, RAMPS[paint].title);
  BINS.forEach((b, i) => {
    const row = document.createElement("div"), dot = document.createElement("i"), text = document.createElement("span");
    row.style.display = "flex"; row.style.gap = "8px"; dot.style.background = RAMPS[paint].colors[i]; text.textContent = b[1];
    row.append(dot, text); box.appendChild(row);
  });
}
const heard = a => (a.ulRssi != null ? "heard you " + a.ulRssi + " dBm" + (a.ulSnr != null ? " / " + a.ulSnr + " dB" : "") + " (unverified)" : "") +
  (a.ulRssi != null && a.dlRssi != null ? ", " : "") +
  (a.dlRssi != null ? "you heard it " + a.dlRssi + " dBm" + (a.dlSnr != null ? " / " + a.dlSnr + " dB" : "") : "");

// A square with rounded corners and a small gap to its neighbours.
function rounded(box) {
  const [[s0, w0], [n0, e0]] = box, gy = (n0 - s0) * .03, gx = (e0 - w0) * .03;
  const s = s0 + gy, n = n0 - gy, w = w0 + gx, e = e0 - gx, ry = (n - s) * .25, rx = (e - w) * .25, ring = [];
  const corner = (a, c, b) => [0, .25, .5, .75, 1].forEach(t => ring.push([0, 1].map(i => (1 - t) * (1 - t) * a[i] + 2 * (1 - t) * t * c[i] + t * t * b[i])));
  corner([s + ry, w], [s, w], [s, w + rx]);
  corner([s, e - rx], [s, e], [s + ry, e]);
  corner([n - ry, e], [n, e], [n, e - rx]);
  corner([n, w + rx], [n, w], [n - ry, w]);
  return ring;
}
const radios = p => (p.answers ? p.answers.map(a => a.node) : [p.node]).filter(Boolean);
function listRadios() {
  const pick = $("node"), have = new Set([...pick.options].map(o => o.value));
  for (const n of new Set(points.flatMap(radios))) if (!have.has(n)) pick.add(new Option("Repeater " + n, n));
}

function draw() {
  layer.clearLayers();
  listRadios();
  const only = $("node").value, alpha = Number($("alpha").value) / 100, edge = $("edges").checked ? 1.5 : 0;
  const paint = $("paint").value;
  drawScale(paint);
  const days = Number($("age").value);
  const from = days ? new Date(Date.now() + 36e6 - days * 864e5).toISOString().slice(0, 10) : "";
  const recent = points.filter(p => p.day >= from && (!only || radios(p).includes(only)));
  const shown = recent.filter(p => !hidden.has(p.result) && (!paint || p[paint] != null));
  const size = Number($("view").value), grid = size || 300, cells = new Map();
  for (const p of shown) {
    const dLat = grid / 111320, row = Math.floor(p.lat / dLat);
    const dLon = dLat / Math.cos((row + .5) * dLat * Math.PI / 180), col = Math.floor(p.lon / dLon);
    let c = cells.get(row + ":" + col);
    if (!c) cells.set(row + ":" + col, c = {box:[[row * dLat, col * dLon], [(row + 1) * dLat, (col + 1) * dLon]], list:[]});
    c.list.push(p);
  }
  if (size) for (const c of cells.values()) {
    const t = TYPES.find(k => c.list.some(p => p.result === k.id)) || TYPES[3];
    const nodes = [...new Set(c.list.map(p => p.node).filter(Boolean))];
    const ok = c.list.filter(p => p.result === "rf" || p.result === "net").length;
    const info = [c.list.length + " pings, " + ok + " answered", "Last: " + c.list.map(p => p.day).sort().pop()];
    TYPES.forEach(k => { const n = c.list.filter(p => p.result === k.id).length; if (n) info.push(k.name + ": " + n); });
    if (nodes.length) info.push("Nodes: " + nodes.join(", "));
    let color = t.color;
    if (paint) {
      const best = Math.max(...c.list.map(p => p[paint]));
      color = shade(paint, best);
      info.push("Best " + (paint === "ulRssi" ? "uplink: " : "downlink: ") + best + " dBm");
    }
    L.polygon(rounded(c.box), {color, weight:edge, opacity:.8, fillColor:color, fillOpacity:alpha}).bindPopup(popup(t.name, info)).addTo(layer);
  } else for (const p of shown) {
    const t = typeOf(p.result);
    const info = [p.day];
    if (p.rtt != null) info.push("Reply in " + p.rtt + " ms");
    if (p.answers) p.answers.forEach(a => info.push((a.node || "Repeater") + ": " + (heard(a) || "answered")));
    else {
      if (p.node) info.push("Node " + p.node);
      if (heard(p)) info.push(heard(p));
    }
    L.circleMarker([p.lat, p.lon], {radius:6, color:"#111", weight:1, fillColor:paint ? shade(paint, p[paint]) : t.color, fillOpacity:1}).bindPopup(popup(t.name, info)).addTo(layer);
  }
  TYPES.forEach(t => { $("n-" + t.id).textContent = recent.filter(p => p.result === t.id).length; });
  const ok = recent.filter(p => p.result === "rf" || p.result === "net").length;
  $("sPings").textContent = recent.length;
  $("sRate").textContent = (recent.length ? Math.round(100 * ok / recent.length) : 0) + "%";
  $("sCells").textContent = cells.size;
  $("sNodes").textContent = new Set(recent.map(p => p.node).filter(Boolean)).size;
  // Node pins stay on top of the squares.
  rnodes.eachLayer(m => m.bringToFront && m.bringToFront());
}

// View settings stay in this browser; the position can be shared in the address.
const PREFS = ["age", "view", "paint", "alpha", "edges", "rmap", "live", "pings", "heat", "groups", "heatlevel"];
const value = el => el.type === "checkbox" ? el.checked : el.value;
function keep() {
  try { localStorage.setItem("view", JSON.stringify(PREFS.map(id => value($(id))))); } catch (e) {}
}
try {
  const old = JSON.parse(localStorage.getItem("view") || "[]");
  PREFS.forEach((id, i) => { if (old[i] != null) $(id)[$(id).type === "checkbox" ? "checked" : "value"] = old[i]; });
} catch (e) {}
const at = location.hash.slice(1).split("/").map(Number);
if (at.length === 3 && at.every(Number.isFinite)) { map.setView([at[1], at[2]], at[0]); fitted = true; }
const fit = () => { if (points.length) map.fitBounds(points.map(p => [p.lat, p.lon]), {maxZoom:15, paddingTopLeft:[24, 110], paddingBottomRight:[24, $("panel").offsetHeight + 40]}); };

TYPES.forEach(t => {
  const b = document.createElement("button"), dot = document.createElement("i"), n = document.createElement("em");
  dot.style.background = t.color; n.id = "n-" + t.id; b.title = t.about;
  b.append(dot, t.name, n);
  b.onclick = () => { if (hidden.has(t.id)) hidden.delete(t.id); else hidden.add(t.id); b.classList.toggle("off"); draw(); };
  $("types").appendChild(b);
});

async function poll() {
  clearTimeout(timer);
  let wait = 15000;
  try {
    const r = await fetch("/api/points?after=" + after);
    if (!r.ok) throw new Error(r.status);
    const data = await r.json();
    for (const p of data.points) { after = p.seq; points.push(p); }
    if (data.points.length) draw();
    if (!fitted && data.points.length) { fitted = true; fit(); }
    if (data.points.length === 5000) wait = 200;
    $("status").textContent = points.length ? "Live. Tap a square for details." : "No pings yet. Be the first.";
  } catch (e) {
    $("status").textContent = "Offline, retrying";
  }
  timer = setTimeout(poll, wait);
}

["age", "view", "paint", "node", "alpha", "edges"].forEach(id => { $(id).onchange = () => { keep(); draw(); }; });
$("fit").onclick = fit;
$("copy").onclick = async () => {
  const c = map.getCenter();
  location.hash = [map.getZoom(), c.lat.toFixed(4), c.lng.toFixed(4)].join("/");
  try { await navigator.clipboard.writeText(location.href); $("status").textContent = "Link copied"; }
  catch (e) { $("status").textContent = "Copy the address from the address bar"; }
};
$("base").onchange = e => setBase(e.target.value);
$("toggle").onclick = () => $("panel").classList.toggle("closed");
if (innerHeight < 700) $("panel").classList.add("closed");
$("me").onclick = () => map.locate({setView:true, maxZoom:15});
map.on("locationerror", () => { $("status").textContent = "Could not get your location"; });
map.on("click", () => { $("hits").textContent = ""; });

// Searched only when asked, as the OpenStreetMap search service requires.
$("find").addEventListener("submit", async e => {
  e.preventDefault();
  const q = $("q").value.trim(), hits = $("hits");
  if (!q) return;
  hits.textContent = "Searching";
  try {
    const b = map.getBounds();
    const box = [b.getWest(), b.getNorth(), b.getEast(), b.getSouth()].join(",");
    const r = await fetch("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=5&q=" + encodeURIComponent(q) + "&viewbox=" + box);
    const found = await r.json();
    hits.textContent = found.length ? "" : "Nothing found";
    for (const f of found) {
      const btn = document.createElement("button");
      btn.textContent = f.display_name;
      btn.onclick = () => {
        const x = f.boundingbox.map(Number);
        map.fitBounds([[x[0], x[2]], [x[1], x[3]]], {maxZoom:16});
        hits.textContent = ""; $("q").blur();
      };
      hits.appendChild(btn);
    }
  } catch (err) { hits.textContent = "Search is unavailable"; }
});

$("clean").addEventListener("click", async e => {
  e.preventDefault();
  const who = prompt("Remove all points from which name? (* removes everything)");
  if (!who) return;
  const admin = prompt("Admin code");
  if (!admin) return;
  const what = who === "*" ? "all=yes" : "who=" + encodeURIComponent(who);
  const r = await fetch("/api/points?" + what, {method:"DELETE", headers:{"x-admin-code": admin}});
  const out = await r.json().catch(() => ({}));
  if (r.ok) { alert("Removed " + out.removed); location.reload(); } else alert("Not removed: " + (out.error || r.status));
});
// Node positions, refreshed as rmap changes. Orange are radio nodes.
let framed = at.length === 3;
const seen = new Map(), pulses = L.layerGroup().addTo(map);
let nodeList = [], queued = [], audio, popped = false, stale = false;
const card = n => popup(n[2] || "Unnamed node", [n[4] || "Node", ...(n[7] ? ["Heard " + ago(n)] : []), ...(n[5] || []), ...activity(n)]);
const activity = n => [
  n[9] != null ? "Announced " + n[9] + (n[9] === 1 ? " time" : " times") : "",
  n[10] != null ? "About " + (n[10] < 1 ? n[10].toFixed(2) : n[10].toFixed(1)) + " an hour lately" : "",
  n[8] != null ? n[8] + (n[8] === 1 ? " hop" : " hops") + " from rmap.world" : ""
].filter(Boolean);
// A standalone repeater is orange, any other radio yellow, backbone blue, anything else green. Several nodes on one spot make one dot:
// blue in the middle if a backbone is there, with a ring for each other type and a white ring
// for a propagation node. A NomadNet entry is a page served by a node, not another kind of link,
// so it adds no ring.
const COLOUR = {alone:"#f97316", radio:"#fde047", backbone:"#a5e8ff", other:"#22c55e", prop:"#fff"};
const hue = n => /propnode/i.test(n[4]) ? COLOUR.prop : n[3] ? (n[11] ? COLOUR.alone : COLOUR.radio) : /backbone/i.test(n[4]) ? COLOUR.backbone : COLOUR.other;
// Faded once nothing has been heard for two days.
const faded = n => n[7] > 0 && age(n) > 172800 ? .35 : 1;
// Dots are page elements, not canvas drawings, which some phones blank out.
function pin(at, colour, rings, solid, lift) {
  const html = "<i style='background:" + colour + ";box-shadow:" + rings + "'></i>";
  return L.marker(at, {opacity:solid, zIndexOffset:lift || 0, icon:L.divIcon({className:"group", html, iconSize:[32, 32], popupAnchor:[0, -8]})});
}
const dot = (at, colour, solid) => pin(at, colour, "none", solid, 1000);
// Radio groups: radios that share frequency, bandwidth and spreading factor get one colour.
const PALETTE = ["#f59e0b", "#22d3ee", "#f472b6", "#a3e635", "#a78bfa", "#fb7185", "#34d399", "#fde047", "#60a5fa", "#fdba74"];
const GREY = "#9ca3af", groupColours = new Map();
const setting = (n, label) => ((n[5] || []).find(t => t.startsWith(label)) || "").slice(label.length);
function radioGroup(n) {
  const f = setting(n, "Frequency "), b = setting(n, "Bandwidth "), s = setting(n, "Spreading factor ");
  return f && b && s ? f + ", " + b.replace(".0 ", " ") + ", SF" + s : "";
}
// A group keeps the colour it was first given while the page is open.
function groupColour(name) {
  if (!name) return GREY;
  if (!groupColours.has(name)) groupColours.set(name, PALETTE[groupColours.size] || GREY);
  return groupColours.get(name);
}
const paintOf = n => $("groups").checked && n[3] ? groupColour(radioGroup(n)) : hue(n);
// With radio groups on, everything that is not a radio steps back.
const solidOf = n => $("groups").checked && !n[3] ? .25 : faded(n);
function groupKey() {
  const box = $("groupkey");
  box.textContent = "";
  if (!$("groups").checked || !$("rmap").checked) return;
  const counts = new Map();
  nodeList.filter(n => n[3] && inView(n)).forEach(n => counts.set(radioGroup(n), (counts.get(radioGroup(n)) || 0) + 1));
  line(box, counts.size ? "Same colour, same settings. They still need to be in range." : "No radios in this view.");
  [...counts].sort((a, b) => b[1] - a[1]).forEach(([name, count]) => {
    const row = document.createElement("div"), mark = document.createElement("i"), text = document.createElement("span");
    mark.style.background = groupColour(name);
    text.textContent = (name || "Settings not listed") + ": " + count;
    row.append(mark, text); box.appendChild(row);
  });
}
// One heat layer for the whole view: each spot adds warmth, so neighbours blend and build up.
map.createPane("heat");
map.getPane("heat").style.zIndex = 350;
map.getPane("heat").style.pointerEvents = "none";
const heat = document.createElement("canvas");
heat.className = "heat leaflet-zoom-hide";
map.getPane("heat").appendChild(heat);
// The usual heat colours from coolest to hottest, looked up by how much warmth a pixel has.
const PALETTE_HEAT = (() => {
  const c = document.createElement("canvas");
  c.width = 256; c.height = 1;
  const g = c.getContext("2d"), ramp = g.createLinearGradient(0, 0, 256, 0);
  [[0, "#0030ff"], [.25, "#005aff"], [.45, "#00dc5a"], [.65, "#ffe100"], [.8, "#ff9d00"], [.95, "#ff2800"]].forEach(([at, colour]) => ramp.addColorStop(at, colour));
  g.fillStyle = ramp; g.fillRect(0, 0, 256, 1);
  return g.getImageData(0, 0, 256, 1).data;
})();
// Silent for two days counts as no heat at all.
const busy = n => n[7] > 0 && age(n) > 172800 ? -1 : n[10] || 0;
function glows() {
  // Drawn past the screen edges so a drag does not show a cut off, and at half size to stay quick.
  const size = map.getSize(), edge = 160, k = .5;
  const w = size.x + 2 * edge, h = size.y + 2 * edge;
  heat.width = Math.round(w * k); heat.height = Math.round(h * k);
  heat.style.width = w + "px"; heat.style.height = h + "px";
  L.DomUtil.setPosition(heat, map.containerPointToLayerPoint([-edge, -edge]));
  if (!$("heat").checked || !$("rmap").checked) return;
  const view = map.getBounds().pad(.2), spots = new Map();
  for (const n of nodeList) {
    const rate = busy(n);
    if (rate < 0 || !view.contains([n[0], n[1]])) continue;
    const key = n[0].toFixed(4) + "," + n[1].toFixed(4);
    if (!spots.has(key) || rate > spots.get(key)[1]) spots.set(key, [n, rate]);
  }
  if (!spots.size) return;
  // Ranked against each other, so quiet areas still show a spread from blue to red.
  const rates = [...spots.values()].map(v => v[1]).sort((a, b) => a - b);
  const g = heat.getContext("2d", {willReadFrequently:true});
  // Zooming out piles spots on top of each other. Each is turned down by how many more neighbours
  // it has than it would at zoom 10, so an area keeps about the same heat at every zoom.
  const out = Math.max(0, 10 - map.getZoom()), at = [...spots.values()].map(([n]) => map.latLngToContainerPoint([n[0], n[1]]));
  const near = (p, reach) => at.filter(q => p.distanceTo(q) < reach).length;
  for (const [n, rate] of spots.values()) {
    const level = rates.length > 1 ? rates.indexOf(rate) / (rates.length - 1) : .5;
    const p = map.latLngToContainerPoint([n[0], n[1]]), x = (p.x + edge) * k, y = (p.y + edge) * k;
    // Shrinks gently as you zoom out, slower than the map does, so the heat is never lost.
    const r = (60 + level * 50) * Math.max(.6, Math.min(1.1, Math.pow(2, (map.getZoom() - 10) * .25))) * k, warm = Math.min(1, (.2 + level * .5) * $("heatlevel").value / 100) * Math.pow(near(p, 60 / Math.pow(2, out)) / near(p, 60), .4);
    const fall = g.createRadialGradient(x, y, 0, x, y, r);
    [[0, 1], [.2, .9], [.45, .6], [.7, .28], [1, 0]].forEach(([at, part]) => fall.addColorStop(at, "rgba(0,0,0," + warm * part + ")"));
    g.fillStyle = fall; g.fillRect(x - r, y - r, 2 * r, 2 * r);
  }
  const image = g.getImageData(0, 0, heat.width, heat.height), d = image.data;
  for (let i = 0; i < d.length; i += 4) {
    const a = d[i + 3];
    if (!a) continue;
    d[i] = PALETTE_HEAT[a * 4]; d[i + 1] = PALETTE_HEAT[a * 4 + 1]; d[i + 2] = PALETTE_HEAT[a * 4 + 2];
    d[i + 3] = Math.min(200, a * 2);
  }
  g.putImageData(image, 0, 0);
}
function group(at, list, solid) {
  const links = list.filter(n => !/nomadnet/i.test(n[4]));
  const radiosHere = links.filter(n => n[3]);
  const there = $("groups").checked && radiosHere.length
    ? [...new Set(radiosHere.map(paintOf))]
    : [COLOUR.backbone, COLOUR.alone, COLOUR.radio, COLOUR.other, COLOUR.prop].filter(c => links.some(n => hue(n) === c));
  if (!there.length) there.push(COLOUR.other);
  const rings = there.slice(1).map((c, i) => "0 0 0 " + (3 + i * 3) + "px " + c).join(",") || "none";
  return pin(at, there[0], rings, solid);
}
function nodeBox(n) {
  const box = card(n);
  line(box, "From rmap.world");
  return box;
}
// The spot that is fanned out, and the lines and dots drawn for it.
let fanned = "", fan = [];
function fold() {
  fan.forEach(m => rnodes.removeLayer(m));
  fan = [];
}
function spread(at, list) {
  fold();
  const centre = map.latLngToContainerPoint([list[0][0], list[0][1]]);
  const spots = list.map((n, i) => {
    // A ring for a few nodes, a spiral for many so they do not sit on each other.
    const many = list.length > 10;
    const r = many ? 34 + i * 4.5 : 46, turn = many ? i * 2.4 : i * 2 * Math.PI / list.length - Math.PI / 2;
    return map.containerPointToLatLng([centre.x + r * Math.cos(turn), centre.y + r * Math.sin(turn)]);
  });
  spots.forEach(p => fan.push(L.polyline([[list[0][0], list[0][1]], p], {color:"#fff", weight:1.5, opacity:.75, interactive:false})));
  list.forEach((n, i) => fan.push(dot(spots[i], paintOf(n), solidOf(n)).bindPopup(nodeBox(n), {maxHeight:260})));
  fan.forEach(m => rnodes.addLayer(m));
}
// A node's NomadNet page is listed apart from its radio or link. Same name, same spot: one device.
function onePerDevice(found) {
  const isPage = n => /nomadnet/i.test(n[4]);
  const list = found.filter(n => !isPage(n)).map(n => n.slice());
  for (const page of found.filter(isPage)) {
    const owners = list.filter(n => n[2] === page[2]);
    if (!owners.length) { list.push(page); continue; }
    for (const n of owners) {
      n[7] = Math.max(n[7], page[7]);
      n[5] = [...(n[5] || []), "Has a NomadNet page"];
    }
  }
  return list;
}
function nodeDots() {
  // Redrawing would close an open info box, so that waits until it is shut.
  if (popped) { stale = true; return; }
  stale = false;
  rnodes.clearLayers();
  fan = [];
  const places = new Map();
  for (const n of nodeList) {
    // Within a few metres counts as the same spot.
    const at = n[0].toFixed(4) + "," + n[1].toFixed(4);
    if (!places.has(at)) places.set(at, []);
    places.get(at).push(n);
  }
  let again;
  for (const [at, found] of places) {
    const list = onePerDevice(found);
    list.sort((a, b) => b[7] - a[7]);
    const n = list[0];
    if (list.length === 1) {
      dot([n[0], n[1]], paintOf(n), solidOf(n)).bindPopup(nodeBox(n), {maxHeight:260}).addTo(rnodes);
      continue;
    }
    group([n[0], n[1]], list, $("groups").checked && !list.some(k => k[3]) ? .25 : faded(n)).on("click", () => { if (fanned === at) { fanned = ""; fold(); } else { fanned = at; spread(at, list); } }).addTo(rnodes);
    if (at === fanned) again = list;
  }
  if (again) spread(fanned, again);
}
// Tapping the map or zooming folds the nodes back up.
map.on("click zoomstart", () => { fanned = ""; fold(); });
map.on("popupopen", () => { popped = true; document.body.classList.add("popping"); });
map.on("popupclose", () => { popped = false; document.body.classList.remove("popping"); if (stale) nodeDots(); });
const WAVE = "<svg viewBox='-40 -40 80 80' width='200' height='200'><circle r='38'/><circle r='38'/><circle r='38'/><path d='M0 -14V-36M0 14V36M-14 0H-36M14 0H36M-10 -10L-26 -26M10 10L26 26M-10 10L-26 26M10 -10L26 -26'/></svg>";
const age = n => Date.now() / 1000 - n[7];
const ago = n => age(n) < 90 ? "just now" : age(n) < 5400 ? Math.round(age(n) / 60) + " min ago" : age(n) < 129600 ? Math.round(age(n) / 3600) + " h ago" : Math.round(age(n) / 86400) + " days ago";
const inView = n => map.getBounds().contains([n[0], n[1]]);
// A sonar-like radio pong with two fading echoes.
let soundOn = false;
function pong(radio) {
  if (!audio || !soundOn) return;
  // Phones pause sound after the screen has been off or another app was used.
  if (audio.state !== "running") audio.resume();
  const now = audio.currentTime, base = radio ? 880 : 660;
  [[0, 1], [.22, .35], [.44, .12]].forEach(([wait, loud]) => {
    const o = audio.createOscillator(), g = audio.createGain(), t = now + wait;
    o.type = "triangle";
    o.frequency.setValueAtTime(base * 1.35, t); o.frequency.exponentialRampToValueAtTime(base, t + .08);
    g.gain.setValueAtTime(.0001, t); g.gain.exponentialRampToValueAtTime(.8 * loud, t + .01); g.gain.exponentialRampToValueAtTime(.0001, t + .5);
    o.connect(g); g.connect(audio.destination); o.start(t); o.stop(t + .55);
  });
}
function pulse(n) {
  if (!$("live").checked || !$("rmap").checked || document.hidden || !inView(n)) return;
  const m = L.marker([n[0], n[1]], {interactive:false, zIndexOffset:-1000, icon:L.divIcon({className:"pulse" + (!n[3] && /backbone/i.test(n[4]) ? " far" : ""), html:WAVE, iconSize:[200, 200]})}).addTo(pulses);
  setTimeout(() => pulses.removeLayer(m), 3400);
  pong(n[3]);
}
// Oldest first, spread out so each one can be seen and heard.
function play(list, over) {
  queued.forEach(clearTimeout);
  const some = list.filter(inView).sort((a, b) => a[7] - b[7]).slice(-60);
  queued = some.map((n, i) => setTimeout(() => pulse(n), 500 + i * Math.min(over / some.length, 1500)));
}
function feed() {
  const box = $("feed");
  box.textContent = "";
  if (!$("rmap").checked) return;
  const here = nodeList.filter(n => n[7] && inView(n)).sort((a, b) => b[7] - a[7]);
  line(box, here.filter(n => age(n) < 3600).length + " nodes heard here in the last hour");
  here.slice(0, 5).forEach(n => {
    const b = document.createElement("button");
    b.textContent = (n[2] || "Unnamed node") + " \u00b7 " + ago(n);
    b.onclick = () => { map.setView([n[0], n[1]], Math.max(map.getZoom(), 12), {animate:false}); pulse(n); };
    box.appendChild(b);
  });
}
map.on("moveend", () => { feed(); glows(); groupKey(); });
map.on("resize", glows);
$("heat").onchange = () => { keep(); glows(); };
$("heatlevel").oninput = () => { keep(); glows(); };
$("groups").onchange = () => { keep(); nodeDots(); groupKey(); };
// Browsers only allow sound after a tap, so the map starts muted.
$("mute").onclick = () => {
  soundOn = !soundOn;
  $("mute").textContent = soundOn ? "\ud83d\udd0a Sound on" : "\ud83d\udd07 Muted";
  if (soundOn) { audio = audio || new (window.AudioContext || window.webkitAudioContext)(); audio.resume(); pong(1); }
};
$("live").onchange = keep;
$("replay").onclick = () => { $("live").checked = true; keep(); play(nodeList.filter(n => age(n) < 3600), 30000); };
let rmapTimer;
function showNodes(list) { nodeList = list; nodeDots(); glows(); groupKey(); }
async function loadRmap() {
  clearTimeout(rmapTimer);
  let wait = 12e4;
  try {
    const r = await fetch("/api/rmap", {signal:AbortSignal.timeout ? AbortSignal.timeout(20000) : undefined});
    if (!r.ok) throw new Error(r.status);
    const data = await r.json();
    showNodes(data.nodes);
    // Kept in this browser, so the next visit has nodes at once, even on a poor connection.
    try { localStorage.setItem("nodes", JSON.stringify(data.nodes)); } catch (e) {}
    const fresh = [], since = data.updated / 1000 - 1800;
    for (const n of data.nodes) {
      const [lat, lon, name] = n;
      const key = lat + "," + lon + "," + name;
      if (n[7] > (seen.get(key) || since)) fresh.push(n);
      seen.set(key, n[7]);
    }
    // With no pings to show, open wide enough to take in the radio nodes around the city.
    const near = data.nodes.filter(n => n[3] && Math.abs(n[0] + 33.87) < 1 && Math.abs(n[1] - 151.21) < 1);
    if (!framed && !points.length && near.length) map.fitBounds(near.map(n => [n[0], n[1]]), {maxZoom:12, padding:[40, 40], animate:false});
    framed = true;
    feed();
    play(fresh, 20000);
  } catch (e) {
    wait = 10000;
    feed();
    line($("feed"), "Nodes did not load. Trying again.");
  }
  rmapTimer = setTimeout(loadRmap, wait);
}
// Phones can drop what is drawn while the page is in the background, so draw it again on return.
document.addEventListener("visibilitychange", () => { if (!document.hidden) { map.invalidateSize(); showNodes(nodeList); loadRmap(); } });
try { const kept = JSON.parse(localStorage.getItem("nodes") || "[]"); if (kept.length) showNodes(kept); } catch (e) {}
$("rmap").onchange = e => { keep(); if (e.target.checked) rnodes.addTo(map); else rnodes.remove(); feed(); glows(); groupKey(); };
if (!$("rmap").checked) rnodes.remove();
$("pings").onchange = e => { keep(); if (e.target.checked) { layer.addTo(map); draw(); } else layer.remove(); };
if (!$("pings").checked) layer.remove();
draw();
poll();
loadRmap();
// Inside Columba Desktop: the app gives the location (from a radio's GPS), opens links in the
// browser and remembers the view. index.js lets nothing but an app on this computer do this.
if (parent !== window) {
  const tell = m => parent.postMessage({wardrive:1, ...m}, "*");
  $("me").onclick = () => tell({ask:"location"});
  document.addEventListener("click", e => {
    const a = e.target.closest && e.target.closest("a[href]");
    if (!a) return;
    e.preventDefault();
    // Removing points asks for the admin code, so that happens in the browser.
    if (a.id === "clean") e.stopImmediatePropagation();
    tell({open: a.id === "clean" ? location.origin + "/" : a.href});
  }, true);
  const where = () => { const c = map.getCenter(); tell({view:[map.getZoom(), c.lat.toFixed(4), c.lng.toFixed(4)].join("/")}); };
  map.on("moveend", where);
  let mine;
  addEventListener("message", e => {
    const at = e.source === parent && e.data && e.data.location;
    if (!Array.isArray(at)) return;
    if (!at.every(Number.isFinite) || at.length !== 2) { $("status").textContent = "No location. Connect a radio that has a GPS."; return; }
    if (mine) mine.remove();
    mine = L.circleMarker(at, {radius:8, color:"#fff", weight:3, fillColor:"#2563eb", fillOpacity:1}).addTo(map);
    map.setView(at, Math.max(map.getZoom(), 15));
  });
  tell({ready:1});
  where();
}
</script>
</body>
</html>`;
