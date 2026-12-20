// A form belongs to one continuous sign-in. Count transitions so even a
// batched A -> signed out -> A change discards the first session's drafts.
export function customerSession(previous, user) {
  const uid = user?.uid ?? null;
  const revision = previous ? previous.revision + Number(previous.uid !== uid) : 0;
  return {user, uid, revision};
}
