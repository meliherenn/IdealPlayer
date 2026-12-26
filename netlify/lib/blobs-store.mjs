import { getStore } from "@netlify/blobs";

export const PAIRING_BLOB_STORE_NAME = "connected-pairings";

export function createNetlifyBlobsPairingStore(storeName = PAIRING_BLOB_STORE_NAME) {
  const store = getStore({ name: storeName, consistency: "strong" });

  return {
    async getWithEtag(key) {
      const result = await store.getWithMetadata(key, {
        type: "text",
        consistency: "strong",
      });
      if (!result) return null;
      let data = null;
      try {
        data = JSON.parse(result.data);
      } catch {
        data = null;
      }
      return { data, etag: result.etag };
    },

    async getExpiresAt(key) {
      const entry = await store.getMetadata(key, { consistency: "strong" });
      return entry?.metadata?.expiresAt ?? null;
    },

    async setIfNew(key, value) {
      return store.setJSON(key, value, { onlyIfNew: true, metadata: expiryMetadata(value) });
    },

    async setIfMatch(key, value, etag) {
      if (!etag) return { modified: false };
      return store.setJSON(key, value, { onlyIfMatch: etag, metadata: expiryMetadata(value) });
    },

    async delete(key) {
      await store.delete(key);
    },

    async *listKeys() {
      for await (const page of store.list({ paginate: true })) {
        for (const blob of page.blobs ?? []) {
          yield blob.key;
        }
      }
    },
  };
}

/** Only the expiry time: metadata can be read without the record, so nothing else belongs in it. */
function expiryMetadata(value) {
  return value?.expiresAt ? { expiresAt: value.expiresAt } : {};
}
