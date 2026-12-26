import React, { useState } from 'react';
import { ShoppingBag } from 'lucide-react';
import { resolveOrderItemImage } from '../orderItemImage.js';

export default function CustomerOrderItemThumbnail({ item, products, compact = false }) {
  const [failedSrc, setFailedSrc] = useState(null);
  const src = resolveOrderItemImage(item, products);
  const frame = compact ? 'w-9 h-9 bg-[#181818]' : 'w-10 h-10 bg-[#1C1C1C]';
  const base = `${frame} rounded-lg border border-[#262626] shrink-0`;

  if (src && src !== failedSrc) {
    return (
      <img
        src={src}
        alt={item.name || 'Product'}
        onError={() => setFailedSrc(src)}
        className={`${base} object-cover`}
      />
    );
  }
  return (
    <div className={`${base} flex items-center justify-center text-[#D4AF37]`}>
      <ShoppingBag size={compact ? 14 : 16} />
    </div>
  );
}
