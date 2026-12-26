import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";

import { config as openConfig } from "../functions/open-pairing.mjs";
import { config as pairingsConfig } from "../functions/pairings.mjs";
import { config as purgeConfig } from "../functions/purge-pairings.mjs";

test("Netlify function configs declare expected paths, rateLimit, and purge schedule", () => {
  assert.equal(openConfig.path, "/api/v2/pairings");
  assert.equal(pairingsConfig.path, "/api/v2/pairings/*");
  for (const { rateLimit } of [openConfig, pairingsConfig]) {
    assert.equal(rateLimit.action, "rate_limit");
    assert.ok(rateLimit.windowLimit > 0);
    assert.ok(rateLimit.windowSize >= 1 && rateLimit.windowSize <= 180);
    assert.deepEqual(rateLimit.aggregateBy, ["ip", "domain"]);
  }
  assert.ok(openConfig.rateLimit.windowLimit < pairingsConfig.rateLimit.windowLimit);
  assert.equal(purgeConfig.schedule, "*/15 * * * *");
});

test("at most two rateLimit rules exist, the Free plan allowance", () => {
  const directory = new URL("../functions/", import.meta.url);
  const rules = readdirSync(directory).filter((name) =>
    readFileSync(new URL(name, directory), "utf8").includes("rateLimit:"),
  );
  assert.equal(rules.length, 2);
});
