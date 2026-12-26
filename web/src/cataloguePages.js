// Keep live search and cart reconciliation complete. Publish only a complete page chain.
export function watchPages(watch, size, publish, fail) {
  const pages = [];
  let closed = false;
  function trim(index) {
    for (const p of pages.splice(index)) p.stop?.();
  }
  function close() { closed = true; trim(0); }
  function attach(index, cursor) {
    const page = {};
    pages[index] = page;
    page.stop = watch(cursor, size, docs => {
      if (closed || pages[index] !== page) return;
      const previous = page.next;
      page.docs = docs;
      page.next = docs.length === size ? docs.at(-1).id : null;
      if (previous !== page.next) {
        trim(index + 1);
        if (page.next) return attach(index + 1, page.next);
      }
      if (pages.at(-1).next !== null) return;
      publish(pages.flatMap(p => p.docs));
    }, error => {
      if (!closed && pages[index] === page) { close(); fail(error); }
    });
  }
  attach(0, null);
  return close;
}
