"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { api, img, money, when, type ItemCard } from "@/lib/api";
import { RequireLogin } from "@/components/RequireLogin";
import { Button, Card, Confirm, Empty, Skeleton, StatusBadge, useAction } from "@/components/ui";

function Mine() {
  const { busy, run } = useAction();
  const [items, setItems] = useState<ItemCard[] | null>(null);
  const [off, setOff] = useState<ItemCard | null>(null);

  const load = useCallback(() => api.get<ItemCard[]>("/api/my/items").then(setItems), []);
  useEffect(() => { load(); }, [load]);

  if (!items) return <Skeleton className="h-64" />;
  if (items.length === 0) return <Empty title="还没有发布过商品" hint="把毕业用不上的东西发布出来吧" action={{ href: "/sell", text: "去发布" }} />;

  const editable = (s: string) => ["PENDING", "ON_SALE", "REJECTED", "OFF_SHELF"].includes(s);
  return (
    <>
      <div className="space-y-3">
        {items.map((it) => {
          const src = img(it.cover);
          return (
            <Card key={it.id} className="!p-3">
              <div className="flex items-center gap-3">
                {/* eslint-disable-next-line @next/next/no-img-element */}
                {src ? <img src={src} alt="" className="h-16 w-20 shrink-0 rounded-lg object-cover" /> : <div className="h-16 w-20 shrink-0 rounded-lg bg-slate-100" />}
                <div className="min-w-0 flex-1">
                  <Link href={`/items/${it.id}`} className="block truncate font-medium text-slate-900 hover:text-indigo-600">{it.title}</Link>
                  <p className="text-xs text-slate-500">{it.category} · 发布于 {when(it.createdAt)}</p>
                  <p className="mt-1 font-semibold text-rose-600 sm:hidden">{money(it.price)}</p>
                </div>
                <span className="hidden font-semibold text-rose-600 sm:inline">{money(it.price)}</span>
                <StatusBadge kind="item" code={it.status.code} label={it.status.label} />
              </div>
              <div className="mt-2 flex justify-end gap-2">
                {editable(it.status.code) && <Link href={`/items/${it.id}/edit`} className="rounded-lg px-2.5 py-1 text-xs font-medium text-indigo-700 ring-1 ring-indigo-200 hover:bg-indigo-50">编辑</Link>}
                {["ON_SALE", "PENDING", "REJECTED"].includes(it.status.code) && <Button size="sm" variant="secondary" disabled={busy} onClick={() => setOff(it)}>下架</Button>}
              </div>
            </Card>
          );
        })}
      </div>
      <Confirm open={!!off} title="确认下架？" body={off ? `「${off.title}」下架后买家将看不到它。` : ""} danger confirmText="下架" onCancel={() => setOff(null)}
        onConfirm={() => { const t = off!; setOff(null); run(() => api.post(`/api/items/${t.id}/off-shelf`), "商品已下架", load); }} />
    </>
  );
}

export default function MyItemsPage() {
  return (
    <RequireLogin>
      <h1 className="mb-6 text-2xl font-bold text-slate-900">我的发布</h1>
      <Mine />
    </RequireLogin>
  );
}
