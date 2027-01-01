// Public coverage map: phones POST points, anyone can view. Removing points needs the admin code.
import { PAGE } from "./page.js";

import { clean, cleanName, cleanNodes, rmapNodes, MAX_BATCH, MAX_NODES, MAX_PER_DAY, MAX_TOTAL, NODES_PER_REPLY } from "./lib.js";

const MAX_BODY = 64 * 1024;
// A spot nobody has pinged for this long drops off the map.
const KEEP_MS = 365 * 86_400_000;

const json = (body, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json", "cache-control": "no-store", "x-content-type-options": "nosniff" },
  });

async function sha256(text) {
  return new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text)));
}

// No code configured, or one too short, means nobody gets in, not everybody.
async function codeOk(given, wanted) {
  if (!wanted || wanted.length < 8) return false;
  const a = await sha256(given || "");
  const b = await sha256(wanted);
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}

// Columns added since the first release. Maps deployed earlier get them on their next request.
const ADDED = { ulRssi: "INTEGER", ulSnr: "REAL", dlRssi: "INTEGER", dlSnr: "REAL", answers: "TEXT" };

async function migrate(env) {
  const { results } = await env.DB.prepare("PRAGMA table_info(points)").all();
  const have = new Set(results.map((c) => c.name));
  for (const [name, type] of Object.entries(ADDED)) {
    if (have.has(name)) continue;
    try {
      await env.DB.prepare(`ALTER TABLE points ADD COLUMN ${name} ${type}`).run();
    } catch (e) {
      // Another instance got there first.
      if (!String(e?.message).includes("duplicate column")) throw e;
    }
  }
}

let ready;
function prepareDb(env) {
  ready ??= env.DB.batch([
    env.DB.prepare(
      "CREATE TABLE IF NOT EXISTS points (seq INTEGER PRIMARY KEY AUTOINCREMENT, id TEXT NOT NULL UNIQUE, " +
        "lat REAL NOT NULL, lon REAL NOT NULL, t INTEGER NOT NULL, result TEXT NOT NULL, who TEXT NOT NULL, " +
        "node TEXT NOT NULL, rtt INTEGER, received INTEGER NOT NULL)",
    ),
    env.DB.prepare("CREATE INDEX IF NOT EXISTS points_received ON points (received)"),
    env.DB.prepare("CREATE TABLE IF NOT EXISTS nodes (hash TEXT PRIMARY KEY, seen INTEGER NOT NULL)"),
    env.DB.prepare("CREATE TABLE IF NOT EXISTS answered (hash TEXT PRIMARY KEY, seen INTEGER NOT NULL)"),
    env.DB.prepare("CREATE TABLE IF NOT EXISTS cache (k TEXT PRIMARY KEY, v TEXT NOT NULL, t INTEGER NOT NULL)"),
  ]).then(() => migrate(env)).catch((e) => { ready = undefined; throw e; });
  return ready;
}

async function addPoints(request, env) {
  const text = await request.text();
  if (text.length > MAX_BODY) return json({ error: "too_large" }, 413);
  let body;
  try { body = JSON.parse(text); } catch { return json({ error: "bad_json" }, 400); }
  if (!Array.isArray(body?.points) || body.points.length > MAX_BATCH) return json({ error: "bad_request" }, 400);
  const now = Date.now();
  const rows = body.points.map((p) => clean(p, now)).filter(Boolean);
  if (rows.length) {
    await env.DB.prepare("DELETE FROM points WHERE t < ?").bind(now - KEEP_MS).run();
    const used = await env.DB.prepare(
      "SELECT (SELECT COUNT(*) FROM points) AS total, (SELECT COUNT(*) FROM points WHERE received > ?) AS today",
    ).bind(now - 86_400_000).first();
    if (used.total >= MAX_TOTAL || used.today >= MAX_PER_DAY) return json({ error: "full" }, 429);
    const insert = env.DB.prepare(
      "INSERT OR IGNORE INTO points (id, lat, lon, t, result, who, node, rtt, received, ulRssi, ulSnr, dlRssi, dlSnr, answers) " +
        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
    );
    await env.DB.batch(rows.map((r) => insert.bind(r.id, r.lat, r.lon, r.t, r.result, r.who, r.node, r.rtt, now, r.ulRssi, r.ulSnr, r.dlRssi, r.dlSnr, r.answers)));
  }
  return json({ accepted: rows.length, rejected: body.points.length - rows.length });
}

async function getPoints(url, env) {
  const after = Number.parseInt(url.searchParams.get("after") || "0", 10) || 0;
  const { results } = await env.DB.prepare(
    // Only the date goes out (Australian eastern time), so nobody can follow a tester by the clock.
    "SELECT seq, lat, lon, date(t / 1000, 'unixepoch', '+10 hours') AS day, result, who, node, rtt, " +
      "ulRssi, ulSnr, dlRssi, dlSnr, answers " +
      "FROM points WHERE seq > ? AND t > ? ORDER BY seq LIMIT 5000",
  ).bind(after, Date.now() - KEEP_MS).all();
  return json({ points: results.map((r) => ({ ...r, answers: r.answers ? JSON.parse(r.answers) : null })) });
}

// Everyone with a name and their totals; the app picks which column to rank by.
async function leaderboard(url, env) {
  const days = Math.min(365, Math.max(1, Number.parseInt(url.searchParams.get("days") || "30", 10) || 30));
  const now = Date.now();
  const { results } = await env.DB.prepare(
    // cell: about 300 m squares at Australian latitudes. A square's pioneer is whoever pinged it first.
    "WITH p AS (SELECT who, result, node, t, CAST((lat + 90) * 371.07 AS INTEGER) * 1000000 + CAST((lon + 180) * 307 AS INTEGER) AS cell " +
      "FROM points WHERE who <> 'anon' AND t > ?1), " +
      "firsts AS (SELECT cell, who, MIN(t) AS t FROM p GROUP BY cell), " +
      "f AS (SELECT who, COUNT(*) AS pioneers FROM firsts WHERE t > ?2 GROUP BY who), " +
      "s AS (SELECT who, COUNT(DISTINCT cell) AS squares, COUNT(*) AS pings, SUM(result IN ('rf', 'net')) AS replies, " +
      "SUM(result = 'net') AS net, COUNT(DISTINCT NULLIF(node, '')) AS nodes FROM p WHERE t > ?2 GROUP BY who) " +
      "SELECT s.*, COALESCE(f.pioneers, 0) AS pioneers FROM s LEFT JOIN f ON f.who = s.who ORDER BY squares DESC, pings DESC LIMIT 500",
  ).bind(now - KEEP_MS, now - days * 86_400_000).all();
  return json({ leaders: results });
}

// Where Reticulum nodes are, from the public list at rmap.world. Kept for a while so rmap is asked rarely.
const RMAP_URL = "https://rmap.world/?json=1";
const RMAP_EVERY_MS = 5 * 60_000;

async function refreshRmap(env) {
  const r = await fetch(RMAP_URL, { headers: { "user-agent": "wardrive-reticulum map" } });
  if (!r.ok) throw new Error("rmap " + r.status);
  const nodes = rmapNodes(await r.json());
  if (!nodes.length) throw new Error("rmap gave no nodes");
  const body = JSON.stringify({ source: "rmap.world", updated: Date.now(), nodes });
  await env.DB.prepare("INSERT OR REPLACE INTO cache (k, v, t) VALUES ('rmap', ?, ?)").bind(body, Date.now()).run();
  return body;
}

async function rmap(env, ctx) {
  const row = await env.DB.prepare("SELECT v, t FROM cache WHERE k = 'rmap'").first();
  let body = row?.v;
  if (!body) body = await refreshRmap(env);
  else if (Date.now() - row.t > RMAP_EVERY_MS) {
    // Marked fresh first, so a busy moment asks rmap once; the old list is served meanwhile.
    await env.DB.prepare("UPDATE cache SET t = ? WHERE k = 'rmap'").bind(Date.now()).run();
    ctx.waitUntil(refreshRmap(env).catch((e) => console.error(e)));
  }
  return new Response(body, { headers: { "content-type": "application/json", "x-content-type-options": "nosniff" } });
}

// Node addresses that answer pings. No positions are stored with them.
async function nodes(request, env) {
  // v=2 lists only nodes that have answered over radio; older apps also sent ones merely heard.
  const table = new URL(request.url).searchParams.get("v") === "2" ? "answered" : "nodes";
  if (request.method === "POST") {
    const text = await request.text();
    if (text.length > MAX_BODY) return json({ error: "too_large" }, 413);
    let body;
    try { body = JSON.parse(text); } catch { return json({ error: "bad_json" }, 400); }
    const found = cleanNodes(body?.nodes).slice(0, NODES_PER_REPLY);
    const now = Date.now();
    const insert = env.DB.prepare(`INSERT OR IGNORE INTO ${table} (hash, seen) VALUES (?,?)`);
    // Anyone can post, so the oldest make room rather than a full list shutting new nodes out.
    const trim = env.DB.prepare(`DELETE FROM ${table} WHERE hash NOT IN (SELECT hash FROM ${table} ORDER BY seen DESC LIMIT ?)`);
    if (found.length) await env.DB.batch([...found.map((h) => insert.bind(h, now)), trim.bind(MAX_NODES)]);
  } else if (request.method !== "GET") {
    return json({ error: "method" }, 405);
  }
  const { results } = await env.DB.prepare(`SELECT hash FROM ${table} ORDER BY seen DESC LIMIT ?`).bind(NODES_PER_REPLY).all();
  return json({ nodes: results.map((r) => r.hash) });
}

// Clean-up: remove one tester's points, or everything. Needs the separate admin code.
async function removePoints(url, request, env) {
  if (!(await codeOk(request.headers.get("x-admin-code"), env.ADMIN_CODE))) return json({ error: "bad_admin_code" }, 403);
  const who = cleanName(url.searchParams.get("who"));
  let done;
  if (who) done = await env.DB.prepare("DELETE FROM points WHERE who = ?").bind(who).run();
  else if (url.searchParams.get("all") === "yes") {
    await env.DB.prepare("DELETE FROM nodes").run();
    await env.DB.prepare("DELETE FROM answered").run();
    done = await env.DB.prepare("DELETE FROM points").run();
  }
  else return json({ error: "bad_request" }, 400);
  return json({ removed: done.meta.changes });
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    if (url.pathname === "/" && request.method === "GET") {
      return new Response(PAGE, {
        headers: {
          "content-type": "text/html; charset=utf-8",
          "referrer-policy": "strict-origin-when-cross-origin",
          "x-content-type-options": "nosniff",
          // Only an app running on the viewer's own computer (Columba Desktop) may show the map inside itself.
          "content-security-policy": "frame-ancestors http://127.0.0.1:* https://127.0.0.1:* http://localhost:* https://localhost:*",
        },
      });
    }
    if (!["/api/points", "/api/nodes", "/api/leaderboard", "/api/rmap"].includes(url.pathname)) return json({ error: "not_found" }, 404);
    try {
      await prepareDb(env);
      if (url.pathname === "/api/nodes") return await nodes(request, env);
      if (url.pathname === "/api/rmap") {
        return request.method === "GET" ? await rmap(env, ctx) : json({ error: "method" }, 405);
      }
      if (url.pathname === "/api/leaderboard") {
        return request.method === "GET" ? await leaderboard(url, env) : json({ error: "method" }, 405);
      }
      if (request.method === "GET") return await getPoints(url, env);
      if (request.method === "POST") return await addPoints(request, env);
      if (request.method === "DELETE") return await removePoints(url, request, env);
      return json({ error: "method" }, 405);
    } catch (e) {
      console.error(e);
      return json({ error: "server" }, 500);
    }
  },
};
