"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { api, ApiError, img, money, when, type ItemCard, type ModerationHit } from "@/lib/api";
import { RequireLogin } from "@/components/RequireLogin";
import { Button, Card, Confirm, Empty, Field, inputCls, Skeleton, StatusBadge, useAction } from "@/components/ui";
import { ModerationEvidence } from "@/components/ModerationEvidence";

function Mine() {
  const { busy, run } = useAction();
  const [items, setItems] = useState<ItemCard[] | null>(null);
  const [off, setOff] = useState<ItemCard | null>(null);
  const [pricing, setPricing] = useState<{ item: ItemCard; value: string } | null>(null);
  const [hits, setHits] = useState<ModerationHit[]>([]);

  const load = useCallback(() => api.get<ItemCard[]>("/api/my/items").then(setItems), []);
  useEffect(() => { load(); }, [load]);

  if (!items) return <Skeleton className="h-64" />;
  if (items.length === 0) return <Empty title="还没有发布过商品" hint="把毕业用不上的东西发布出来吧" action={{ href: "/sell", text: "去发布" }} />;

  return (
    <>
      <div className="space-y-3">
        {items.map((it) => {
          const src = img(it.cover);
          return (
            <Card key={it.id} className="!p-3">
              <div className="flex flex-wrap items-center gap-3 sm:flex-nowrap">
                {/* eslint-disable-next-line @next/next/no-img-element */}
                {src ? <img src={src} alt="" className="h-16 w-20 shrink-0 rounded-lg object-cover" /> : <div className="h-16 w-20 shrink-0 rounded-lg bg-slate-100" />}
                <div className="min-w-0 flex-1 basis-32">
                  <Link href={`/items/${it.id}`} className="block truncate font-medium text-slate-900 hover:text-indigo-600">{it.title}</Link>
                  <p className="text-xs text-slate-500">{it.category} · 发布于 {when(it.createdAt)}</p>
                  <p className="mt-1 font-semibold text-rose-600 sm:hidden">{money(it.price)}</p>
                </div>
                <span className="hidden font-semibold text-rose-600 sm:inline">{money(it.price)}</span>
                <StatusBadge kind="item" code={it.status.code} label={it.status.label} />
              </div>
              <div className="mt-2 space-y-1 text-xs text-slate-500">
                {it.originPrice != null && it.originPrice !== it.price && <p>原价 <del>{money(it.originPrice)}</del></p>}
                {it.negotiable && <p>接受议价</p>}
                {it.expireAt && <p>到期时间：{when(it.expireAt)}</p>}
                {it.refreshedAt && <p>最近刷新：{when(it.refreshedAt)}</p>}
                {it.offShelfReason === "EXPIRED" && <p className="text-amber-700">已到期自动下架，编辑并重新提交审核后可再次上架。</p>}
                {it.offShelfReason === "SELLER_SUSPENDED" && <p className="text-rose-700">卖家资格已被取消，商品已下架；资格恢复前不能重新上架。</p>}
              </div>
              <div className="mt-2 flex flex-wrap justify-end gap-2">
                {["DRAFT", "PENDING", "ON_SALE", "REJECTED", "OFF_SHELF"].includes(it.status.code) && <Link href={`/items/${it.id}/edit`} className="rounded-lg px-2.5 py-1 text-xs font-medium text-indigo-700 ring-1 ring-indigo-200 hover:bg-indigo-50">编辑</Link>}
                {it.status.code === "DRAFT" && <Button size="sm" disabled={busy} onClick={() => { setHits([]); run(async () => { try { return await api.post(`/api/items/${it.id}/publish`); } catch (e) { if (e instanceof ApiError) setHits(e.hits); throw e; } }, "已提交审核", load); }}>提交审核</Button>}
                {it.status.code === "ON_SALE" && <>
                  <Button size="sm" variant="secondary" disabled={busy} onClick={() => run(() => api.post(`/api/items/${it.id}/refresh`), "商品已刷新，有效期不变", load)}>刷新</Button>
                  <Button size="sm" variant="secondary" disabled={busy} onClick={() => setPricing({ item: it, value: String(it.price) })}>调整价格</Button>
                </>}
                {["ON_SALE", "PENDING", "REJECTED"].includes(it.status.code) && <Button size="sm" variant="secondary" disabled={busy} onClick={() => setOff(it)}>下架</Button>}
              </div>
            </Card>
          );
        })}
      </div>
      <p className="mt-3 text-xs text-slate-500">刷新仅调整在售商品的展示排序，不会延长有效期；每日额度由服务器统一计算。</p>
      <ModerationEvidence hits={hits} />
      {pricing && (
        <div className="fixed inset-0 z-40 flex items-end justify-center bg-slate-900/40 p-4 sm:items-center" role="dialog" aria-modal="true" aria-labelledby="price-title">
          <form className="w-full max-w-sm space-y-4 rounded-2xl bg-white p-5 shadow-xl" onSubmit={(e) => {
            e.preventDefault();
            const target = pricing;
            run(() => api.post(`/api/items/${target.item.id}/price`, { price: Number(target.value) }), "价格已更新", () => { setPricing(null); load(); });
          }}>
            <h2 id="price-title" className="font-semibold text-slate-900">调整价格</h2>
            <p className="break-words text-sm text-slate-600">{pricing.item.title} · 当前 {money(pricing.item.price)}</p>
            <Field label="新价格（元）"><input name="price" type="number" inputMode="decimal" min="0.01" step="0.01" required autoFocus value={pricing.value} onChange={(e) => setPricing({ ...pricing, value: e.target.value })} className={inputCls} /></Field>
            <p className="text-xs text-slate-500">调整价格无需重新审核；降价后会通知收藏该商品的用户。</p>
            <div className="flex justify-end gap-2">
              <Button type="button" variant="secondary" disabled={busy} onClick={() => setPricing(null)}>取消</Button>
              <Button type="submit" disabled={busy}>{busy ? "保存中…" : "保存价格"}</Button>
            </div>
          </form>
        </div>
      )}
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
