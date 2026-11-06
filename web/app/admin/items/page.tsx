"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { api, img, money, when, type ItemCard, type Page } from "@/lib/api";
import { Button, Card, Empty, inputCls, Pager, Skeleton, useAction } from "@/components/ui";

interface BatchResult { ok: number; failed: { id: number; reason: string }[]; succeeded: number[] }
export default function ReviewPage() {
  const { busy, run } = useAction();
  const [page, setPage] = useState(0);
  const [data, setData] = useState<Page<ItemCard> | null>(null);
  const [rejecting, setRejecting] = useState<{ id: number; reason: string } | null>(null);
  const [selected, setSelected] = useState<number[]>([]);
  const [result, setResult] = useState<BatchResult | null>(null);

  const load = useCallback(() => api.get<Page<ItemCard>>(`/api/admin/items/pending?page=${page}`).then(setData), [page]);
  useEffect(() => { load(); }, [load]);

  // 当前页处理完后会少一条；若这一页空了且不是第一页，退回上一页。
  const after = () => (data && data.content.length === 1 && page > 0 ? setPage(page - 1) : load());

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-bold text-slate-900">商品审核</h1>
      <Card className="space-y-3">
        <p className="text-sm">已选择 {selected.length}/50 件（可跨页选择）。逐件提交，失败不会撤销已通过的商品。</p>
        <div className="flex flex-wrap gap-2"><Button disabled={busy || selected.length === 0} onClick={() => run(async () => { const response = await api.post<BatchResult>("/api/admin/items/batch-approve", { ids: selected }); setResult(response); setSelected([]); await load(); }, "批量审核已完成，请查看逐项结果")}>批量通过</Button><Button variant="secondary" disabled={busy || selected.length === 0} onClick={() => setSelected([])}>清空选择</Button></div>
      </Card>
      {result && <Card className="space-y-2" ><h2 className="font-semibold" role="status">批量结果：成功 {result.ok} 件，失败 {result.failed.length} 件</h2><ul className="space-y-1 break-words text-sm">{result.succeeded.map((id) => <li key={id}>#{id}：审核通过</li>)}{result.failed.map((failure) => <li key={failure.id} className="text-rose-700">#{failure.id}：{failure.reason}</li>)}</ul></Card>}
      {!data && <Skeleton className="h-48" />}
      {data && data.content.length === 0 && <Empty title="没有待审核的商品" hint="新发布的商品会出现在这里" />}
      {data?.content.map((it) => {
        const src = img(it.cover);
        return (
          <Card key={it.id} className="space-y-3">
            <label className="flex items-center gap-2 text-sm"><input type="checkbox" aria-label={`选择商品 ${it.id}`} checked={selected.includes(it.id)} disabled={busy || (!selected.includes(it.id) && selected.length >= 50)} onChange={(e) => setSelected((ids) => e.target.checked ? [...ids, it.id] : ids.filter((id) => id !== it.id))} />选择 #{it.id}</label>
            <div className="flex flex-wrap gap-4">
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
