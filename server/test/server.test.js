import { test } from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import worker from "../src/index.js";
import { clean, cleanNodes, rmapNodes } from "../src/lib.js";

const now = Date.now();
const good = { id: "a:1", lat: -33.87, lon: 151.21, t: now, result: "rf", who: "tester", node: "0123abcd", rtt: 900 };

test("accepts a good point and strips markup from names", () => {
  assert.equal(clean(good, now).result, "rf");
  assert.equal(clean({ ...good, who: "<img src=x>" }, now).who, "img srcx");
});

test("rejects bad points", () => {
  for (const bad of [{ lat: 200 }, { lon: NaN }, { t: now + 3_600_000 }, { result: "x" }, { id: "a b" }]) {
    assert.equal(clean({ ...good, ...bad }, now), null, JSON.stringify(bad));
  }
});

test("node addresses are checked and de-duplicated", () => {
  const hash = "0123456789abcdef0123456789abcdef";
  assert.deepEqual(cleanNodes([hash, hash, "nope", 5, hash.toUpperCase()]), [hash]);
  assert.deepEqual(cleanNodes("x"), []);
});

test("removing points needs the admin code", async () => {
  const DB = { prepare: () => ({ bind() { return this; }, all: async () => ({ results: [] }), run: async () => ({}) }), batch: async () => [] };
  for (const env of [{ DB }, { DB, ADMIN_CODE: "abcdefgh1234" }]) {
    const r = await worker.fetch(new Request("https://x/api/points?all=yes", { method: "DELETE", headers: { "x-admin-code": "wrong-code-here" } }), env);
    assert.equal(r.status, 403);
  }
});

test("only positions and names are taken from rmap", () => {
  const got = rmapNodes({ nodes: [
    { lat: -33.9, lon: 151.2, display_name: "<b>Hill", node_type: "RNode_LoRa", ifac_netkey: "secret", host: "h", hash: "ab".repeat(16), transport_id: "not-hex" },
    { lat: 0, lon: 0 }, { lat: null, lon: 1 }, { display_name: "nowhere" },
  ] });
  assert.deepEqual(got, [[-33.9, 151.2, "bHill", 1, "RNode_LoRa", [], ["ab".repeat(16), ""], 0, null, null, null, 0]]);
});

test("passes on hops and how often a node announces", () => {
  const [node] = rmapNodes({ nodes: [{ lat: 1, lon: 2, hops: 8, announce_count: 123, announce_rate: 4.70912 }] });
  assert.deepEqual(node.slice(8), [8, 123, 4.709, 0]);
  const [alone] = rmapNodes({ nodes: [{ lat: 1, lon: 2, node_type: "RNode_LoRa", transport_software: "Rrptr" }] });
  assert.equal(alone[11], 1);
});

test("keeps sensible signal figures and drops the rest", () => {
  const row = clean({ ...good, ulRssi: -101, ulSnr: -7.25, dlRssi: "-90", dlSnr: 999,
    answers: [{ node: "0123abcd", ulRssi: -101, dlRssi: -95 }, { node: "<b>" }, null, 5] }, now);
  assert.deepEqual([row.ulRssi, row.ulSnr, row.dlRssi, row.dlSnr], [-101, -7.25, null, null]);
  assert.deepEqual(JSON.parse(row.answers), [{ node: "0123abcd", ulRssi: -101, ulSnr: null, dlRssi: -95, dlSnr: null }]);
});

test("points from older apps still arrive, and answers are capped", () => {
  const old = clean(good, now);
  assert.deepEqual([old.ulRssi, old.dlRssi, old.answers], [null, null, null]);
  const many = clean({ ...good, answers: Array(9).fill({ node: "0123abcd" }) }, now);
  assert.equal(JSON.parse(many.answers).length, 4);
});

// A stand-in for D1 on top of Node's SQLite, to run the real queries.
function d1(db) {
  const statement = (sql, args = []) => ({
    bind: (...a) => statement(sql, a),
    all: async () => ({ results: db.prepare(sql).all(...args).map((r) => ({ ...r })) }),
    first: async () => ({ ...db.prepare(sql).get(...args) }),
    run: async () => ({ meta: { changes: Number(db.prepare(sql).run(...args).changes) } }),
  });
  return { prepare: (sql) => statement(sql), batch: async (list) => { for (const s of list) await s.run(); return []; } };
}

test("an existing database gains the new columns and keeps its points", async () => {
  const db = new DatabaseSync(":memory:");
  db.exec("CREATE TABLE points (seq INTEGER PRIMARY KEY AUTOINCREMENT, id TEXT NOT NULL UNIQUE, lat REAL NOT NULL, " +
    "lon REAL NOT NULL, t INTEGER NOT NULL, result TEXT NOT NULL, who TEXT NOT NULL, node TEXT NOT NULL, rtt INTEGER, received INTEGER NOT NULL)");
  db.prepare("INSERT INTO points (id, lat, lon, t, result, who, node, rtt, received) VALUES ('old:1', 1, 2, ?, 'rf', 'a', '', 5, ?)").run(now, now);
  // A fresh copy of the worker, which has not prepared any database yet.
  const { default: fresh } = await import("../src/index.js?migration");
  const env = { DB: d1(db) };
  const posted = await fresh.fetch(new Request("https://x/api/points", { method: "POST",
    body: JSON.stringify({ points: [{ ...good, id: "new:1", ulRssi: -100, answers: [{ node: "0123abcd", ulRssi: -100 }] }] }) }), env);
  assert.deepEqual(await posted.json(), { accepted: 1, rejected: 0 });
  const { points } = await (await fresh.fetch(new Request("https://x/api/points"), env)).json();
  assert.deepEqual(points.map((p) => [p.ulRssi, p.answers?.[0].node ?? null]), [[null, null], [-100, "0123abcd"]]);
});

test("only an app on the same computer may show the map inside itself", async () => {
  const r = await worker.fetch(new Request("https://x/"), {});
  const rule = r.headers.get("content-security-policy");
  assert.equal(r.headers.get("x-frame-options"), null);
  assert.match(rule, /^frame-ancestors /);
  for (const from of rule.split(" ").slice(1)) assert.match(from, /^https?:\/\/(127\.0\.0\.1|localhost):\*$/);
});
