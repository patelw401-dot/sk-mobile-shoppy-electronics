import { createSuccessfulReadCache } from './successfulReadCache.js';

// Public banner art only. Do not cache stock, eligibility or offer terms.
export function bannerImages(load, now = Date.now) {
  const entries = new Map();
  return async id => {
    let entry = entries.get(id);
    if (!entry) entry = createSuccessfulReadCache({ ttlMs: 60000, now });
    entries.delete(id);
    entries.set(id, entry);
    if (entries.size > 12) entries.delete(entries.keys().next().value);
    const result = await entry.read(async () => {
      const image = await load(id);
      return { success: Boolean(image), image };
    });
    return result.image;
  };
}
