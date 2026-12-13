// Short-lived cache for public, non-transactional reads only.
export function createSuccessfulReadCache({ ttlMs, now = Date.now }) {
  let cached = null, pending = null, revision = 0;
  return {
    read(loader) {
      const age = cached ? now() - cached.at : -1;
      if (cached && age >= 0 && age < ttlMs) return Promise.resolve(cached.value);
      if (pending) return pending;
      const started = revision;
      const request = Promise.resolve().then(loader).then(value => {
        if (revision === started && value?.success === true) cached = { value, at: now() };
        return value;
      }).finally(() => {
        if (pending === request) pending = null;
      });
      pending = request;
      return request;
    },
    invalidate() {
      revision++;
      cached = null;
      pending = null;
    }
  };
}
