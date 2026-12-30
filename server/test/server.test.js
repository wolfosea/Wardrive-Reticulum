import { test } from "node:test";
import assert from "node:assert/strict";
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
  const DB = { prepare: () => ({ bind() { return this; } }), batch: async () => [] };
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
  assert.deepEqual(got, [[-33.9, 151.2, "bHill", 1, "RNode_LoRa", [], ["ab".repeat(16), ""]]]);
});
