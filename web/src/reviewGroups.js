// Batch new cards together without re-reading previous batches on Load More.
export function reviewGroups(watch, update) {
  const refs = new Map(), groups = new Set();
  let timer;
  function flush() {
    const needed = new Set(refs.keys());
    for (const group of groups) {
      if (!group.ids.some(id => refs.has(id))) {
        groups.delete(group);
        group.stop();
        update(group.ids, null);
      } else group.ids.forEach(id => needed.delete(id));
    }
    const ids = [...needed];
    while (ids.length) {
      const group = {ids:ids.splice(0, 20)};
      groups.add(group);
      group.stop = watch(group.ids, rows => {
        if (groups.has(group)) update(group.ids, rows);
      });
    }
  }
  function schedule() { clearTimeout(timer); timer = setTimeout(flush, 25); }
  return id => {
    if (!id) return;
    refs.set(id, (refs.get(id) || 0) + 1);
    schedule();
    return () => {
      if (refs.get(id) === 1) refs.delete(id);
      else refs.set(id, refs.get(id) - 1);
      schedule();
    };
  };
}
