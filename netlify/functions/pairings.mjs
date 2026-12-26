import { createNetlifyBlobsPairingStore } from "../lib/blobs-store.mjs";
import { handlePairingRequest } from "../lib/pairing-core.mjs";

export default async (request) => {
  const store = createNetlifyBlobsPairingStore();
  return handlePairingRequest(request, store);
};

// The Free plan allows 2 code-based rateLimit rules per project: this one and open-pairing.mjs.
export const config = {
  path: "/api/v2/pairings/*",
  rateLimit: {
    windowLimit: 120,
    windowSize: 60,
    aggregateBy: ["ip", "domain"],
    action: "rate_limit",
  },
};
