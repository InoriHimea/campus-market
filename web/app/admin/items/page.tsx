"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { api, img, money, when, type ItemCard, type Page } from "@/lib/api";
import { Button, Card, Empty, inputCls, Pager, Skeleton, useAction } from "@/components/ui";

export default function ReviewPage() {
  const { busy, run } = useAction();
  const [page, setPage] = useState(0);
  const [data, setData] = useState<Page<ItemCard> | null>(null);
  const [rejecting, setRejecting] = useState<{ id: number; reason: string } | null>(null);

  const load = useCallback(() => api.get<Page<ItemCard>>(`/api/admin/items/pending?page=${page}`).then(setData), [page]);
  useEffect(() => { load(); }, [load]);

  // 当前页处理完后会少一条；若这一页空了且不是第一页，退回上一页。
  const after = () => (data && data.content.length === 1 && page > 0 ? setPage(page - 1) : load());

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-bold text-slate-900">商品审核</h1>
      {!data && <Skeleton className="h-48" />}
      {data && data.content.length === 0 && <Empty title="没有待审核的商品" hint="新发布的商品会出现在这里" />}
      {data?.content.map((it) => {
        const src = img(it.cover);
        return (
          <Card key={it.id} className="space-y-3">
            <div className="flex gap-4">
              {/* eslint-disable-next-line @next/next/no-img-element */}
              {src ? <img src={src} alt="" className="h-24 w-32 shrink-0 rounded-lg object-cover" /> : null}
              <div className="min-w-0 flex-1">
                <Link href={`/items/${it.id}`} target="_blank" className="font-medium text-slate-900 hover:text-indigo-600">{it.title}</Link>
                <p className="mt-1 text-sm text-slate-500">{it.category} · {it.condition.label} · 卖家 {it.seller.nickname} · {when(it.createdAt)}</p>
                <p className="mt-1 text-lg font-semibold text-rose-600">{money(it.price)}</p>
              </div>
              <div className="flex shrink-0 flex-col gap-2">
                <Button size="sm" variant="success" disabled={busy} onClick={() => run(() => api.post(`/api/admin/items/${it.id}/approve`), "审核通过，商品已上架", after)}>通过</Button>
                <Button size="sm" variant="danger" disabled={busy} onClick={() => setRejecting({ id: it.id, reason: "" })}>驳回</Button>
              </div>
            </div>
            {rejecting?.id === it.id && (
              <div className="flex flex-col gap-2 sm:flex-row">
                <input className={inputCls} autoFocus maxLength={200} placeholder="驳回理由（必填，卖家可见）" value={rejecting.reason} onChange={(e) => setRejecting({ id: it.id, reason: e.target.value })} />
                <div className="flex gap-2">
                  <Button size="sm" variant="danger" disabled={busy || !rejecting.reason.trim()} onClick={() => run(() => api.post(`/api/admin/items/${it.id}/reject`, { reason: rejecting.reason }), "已驳回", () => { setRejecting(null); after(); })}>确认驳回</Button>
                  <Button size="sm" variant="secondary" onClick={() => setRejecting(null)}>取消</Button>
                </div>
              </div>
            )}
          </Card>
        );
      })}
      {data && <Pager page={data.page} totalPages={data.totalPages} onPage={setPage} />}
    </div>
  );
}
