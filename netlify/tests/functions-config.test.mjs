import { test } from "node:test";
import assert from "node:assert/strict";

import { config as pairingsConfig } from "../functions/pairings.mjs";
import { config as purgeConfig } from "../functions/purge-pairings.mjs";

test("Netlify function configs declare expected paths, rateLimit, and purge schedule", () => {
  assert.deepEqual(pairingsConfig.path, ["/api/v2/pairings", "/api/v2/pairings/*"]);
  assert.equal(pairingsConfig.rateLimit.action, "rate_limit");
  assert.ok(pairingsConfig.rateLimit.windowLimit > 0);
  assert.ok(pairingsConfig.rateLimit.windowSize >= 1 && pairingsConfig.rateLimit.windowSize <= 180);
  assert.deepEqual(pairingsConfig.rateLimit.aggregateBy, ["ip", "domain"]);
  assert.equal(purgeConfig.schedule, "*/15 * * * *");
});
