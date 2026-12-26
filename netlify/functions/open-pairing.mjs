import { createNetlifyBlobsPairingStore } from "../lib/blobs-store.mjs";
import { handlePairingRequest } from "../lib/pairing-core.mjs";

export default async (request) => {
  const store = createNetlifyBlobsPairingStore();
  return handlePairingRequest(request, store);
};

// Everything else needs a code opened here, so this limit also bounds how much one address can
// upload and store. A TV opens one code per QR screen.
export const config = {
  path: "/api/v2/pairings",
  rateLimit: {
    windowLimit: 20,
    windowSize: 60,
    aggregateBy: ["ip", "domain"],
    action: "rate_limit",
  },
};
