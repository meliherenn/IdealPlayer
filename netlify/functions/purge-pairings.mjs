import { createNetlifyBlobsPairingStore } from "../lib/blobs-store.mjs";
import { purgeExpiredPairings } from "../lib/pairing-core.mjs";

export default async () => {
  const store = createNetlifyBlobsPairingStore();
  await purgeExpiredPairings(store);
  return new Response(null, {
    status: 204,
    headers: {
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
    },
  });
};

export const config = {
  schedule: "*/15 * * * *",
};
