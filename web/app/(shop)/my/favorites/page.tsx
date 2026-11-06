"use client";

import { useEffect, useState } from "react";
import { api, type ItemCard } from "@/lib/api";
import { ItemCardView } from "@/components/ItemCardView";
import { RequireLogin } from "@/components/RequireLogin";
import { Empty, Skeleton } from "@/components/ui";

function Favs() {
  const [items, setItems] = useState<ItemCard[] | null>(null);
  useEffect(() => { api.get<ItemCard[]>("/api/my/favorites").then(setItems); }, []);
  if (!items) return <Skeleton className="h-64" />;
  if (items.length === 0) return <Empty title="还没有收藏" hint="看到喜欢的商品，点一下收藏就能在这里找到" action={{ href: "/", text: "去逛逛" }} />;
  return (
    <div className="grid grid-cols-2 gap-4 md:grid-cols-3 lg:grid-cols-4">
      {items.map((it) => <ItemCardView key={it.id} item={it} showStatus />)}
    </div>
  );
}

export default function FavoritesPage() {
  return (
    <RequireLogin>
      <h1 className="mb-6 text-2xl font-bold text-slate-900">我的收藏</h1>
      <Favs />
    </RequireLogin>
  );
}
