import { createNetlifyBlobsPairingStore } from "../lib/blobs-store.mjs";
import { handlePairingRequest } from "../lib/pairing-core.mjs";

export default async (request) => {
  const store = createNetlifyBlobsPairingStore();
  return handlePairingRequest(request, store);
};

// Free plan allows up to 2 code-based rateLimit rules per project. Keeping all pairing routes
// in one function with two static URLPattern paths stays within the Free tier allowance.
export const config = {
  path: ["/api/v2/pairings", "/api/v2/pairings/*"],
  rateLimit: {
    windowLimit: 120,
    windowSize: 60,
    aggregateBy: ["ip", "domain"],
    action: "rate_limit",
  },
};
