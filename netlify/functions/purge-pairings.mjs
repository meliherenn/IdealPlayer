import { createNetlifyBlobsPairingStore } from "../lib/blobs-store.mjs";
import { purgeExpiredPairings } from "../lib/pairing-core.mjs";

export default async () => {
  const store = createNetlifyBlobsPairingStore();
  const { failed } = await purgeExpiredPairings(store);
  // The count only: keys are pairing codes.
  if (failed > 0) console.error(`Pairing cleanup skipped ${failed} records.`);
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
