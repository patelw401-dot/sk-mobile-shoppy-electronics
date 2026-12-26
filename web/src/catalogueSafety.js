const normalized = value => String(value || '').trim().toLowerCase();
export const categoryOf = product => normalized(product.categorySlug) || normalized(product.category);

export function checkProductEdit(current, edit) {
  if (!current && Object.hasOwn(edit, 'expectedStock')) throw Error('Product was removed. Refresh the catalogue.');
  if (!current) return;
  if (current.archived === true) throw Error('Product was archived. Refresh the catalogue.');
  if (edit.expectedCategory && categoryOf(current) !== normalized(edit.expectedCategory)) throw Error('Category changed. Reopen this product.');
  if (Object.hasOwn(edit, 'expectedStock') && (current.stock ?? 0) !== edit.expectedStock) throw Error('Stock changed. Reopen product before saving.');
}

// Re-read affected documents before any write. Firestore retries concurrent edits.
export async function moveAndDelete(tx, source, target, products, slug, destination, stamp, version) {
  const from = normalized(slug);
  const to = normalized(destination);
  const aliases = from === 'smartphones' ? ['mobile','phone'] : [];
  const matches = p => !p.archived && [from,normalized(source.id),...aliases].includes(categoryOf(p));
  const live = await tx.get(source);
  if (!live.exists() || !from || normalized(live.data().slug || source.id) !== from)
    throw Error('Category changed. Refresh categories.');
  if (live.data().membershipVersion !== version) throw Error('Products were added. Refresh categories.');
  const affected = products.filter(p => matches(p.data()));
  if (affected.length && !to) throw Error('Products still use this category. Choose a destination.');
  if (to) {
    if (!target || target.id === source.id || from === to) throw Error('Choose a different category.');
    const next = await tx.get(target);
    if (!next.exists() || normalized(next.data().slug || target.id) !== to)
      throw Error('Destination changed. Refresh categories.');
  }
  const rows = await Promise.all(affected.map(p => tx.get(p.ref)));
  if (rows.some(p => !p.exists() || !matches(p.data()))) throw Error('Products changed. Refresh categories.');
  for (const p of rows) tx.update(p.ref, {category:to,categorySlug:to,updatedAt:stamp});
  if (rows.length) tx.update(target,{membershipVersion:crypto.randomUUID()});
  tx.delete(source);
  return rows.length;
}
