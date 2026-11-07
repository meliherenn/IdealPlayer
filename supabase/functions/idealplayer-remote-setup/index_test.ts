import { handleRequest } from "./index.ts";

Deno.test("disabled service rejects create, public status and duplicate credential delivery", async () => {
  // This test runs without network permission. Any accidental PostgREST call fails the test.
  for (const [method, route] of [
    ["POST", "/api/pairings"],
    ["GET", "/api/pairings/A7K9Q2BC"],
    ["POST", "/api/pairings/A7K9Q2BC/playlist"],
    ["POST", "/api/pairings/A7K9Q2BC/playlist"],
    ["GET", "/api/pairings/A7K9Q2BC"],
  ]) {
    const response = await handleRequest(new Request(`https://example.test${route}`, {
      method, ...(method === "POST" ? { body: '{"password":"synthetic-secret"}' } : {}),
    }));
    if (response.status !== 503) throw new Error(`Expected closed service: ${method} ${route}`);
    const body = await response.json();
    if (body.error !== "remote_setup_unavailable" || "payload" in body) throw new Error("Unexpected secret-bearing response");
    if (response.headers.get("Cache-Control") !== "no-store") throw new Error("Response must not be cached");
  }
});
