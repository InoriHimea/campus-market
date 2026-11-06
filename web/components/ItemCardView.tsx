"use client";

import Link from "next/link";
import { img, money, type ItemCard } from "@/lib/api";
import { StatusBadge } from "@/components/ui";
import { useItemExposure } from "@/components/useItemExposure";

export function ItemCardView({ item, showStatus }: { item: ItemCard; showStatus?: boolean }) {
  const src = img(item.cover);
  const exposure = useItemExposure<HTMLAnchorElement>("item.browse", item.status.code === "ON_SALE" ? item.id : null);
  return (
    <Link ref={exposure} href={`/items/${item.id}`}
      className="group flex flex-col overflow-hidden rounded-2xl bg-white shadow-sm ring-1 ring-slate-200/70 transition hover:-translate-y-0.5 hover:shadow-md">
      <div className="relative aspect-[4/3] overflow-hidden bg-slate-100">
        {src ? (
          // eslint-disable-next-line @next/next/no-img-element
          <img src={src} alt={item.title} className="h-full w-full object-cover transition duration-300 group-hover:scale-105" loading="lazy" />
        ) : (
          <div className="flex h-full items-center justify-center text-slate-300">无图</div>
        )}
        <span className="absolute left-2 top-2 rounded-md bg-white/90 px-1.5 py-0.5 text-xs text-slate-600 backdrop-blur">{item.condition.label}</span>
        {showStatus && (
          <span className="absolute right-2 top-2"><StatusBadge kind="item" code={item.status.code} label={item.status.label} /></span>
        )}
      </div>
      <div className="flex flex-1 flex-col gap-1 p-3.5">
        <h3 className="line-clamp-2 min-h-[2.5rem] text-sm font-medium text-slate-900">{item.title}</h3>
        <div className="mt-auto flex flex-wrap items-end justify-between gap-1 pt-2">
          <div className="min-w-0">
            <span className="text-lg font-semibold text-rose-600">{money(item.price)}</span>
            {item.originPrice != null && item.originPrice !== item.price && <del className="ml-2 text-xs text-slate-400">{money(item.originPrice)}</del>}
            {item.negotiable && <span className="ml-2 text-xs text-indigo-600">可议价</span>}
          </div>
          <span className="min-w-0 truncate text-xs text-slate-400">{item.category} · {item.seller.nickname}</span>
        </div>
      </div>
    </Link>
  );
}
