"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { api, ApiError, money, when, type PriceOffer, type Order } from "@/lib/api";
import { Badge, Button, Card, Empty, Skeleton, useAction } from "@/components/ui";

const labels = { PENDING: "待卖家处理", ACCEPTED: "已接受", REJECTED: "已拒绝", EXPIRED: "已过期" };

export function OfferList({ itemId, seller = false, tab = "buy", refresh = 0 }: { itemId?: number; seller?: boolean; tab?: "buy" | "sell"; refresh?: number }) {
  const [offers, setOffers] = useState<PriceOffer[] | null>(null);
  const [error, setError] = useState("");
  const { busy, run } = useAction();
  const load = useCallback(async () => {
    try {
      setOffers(await api.get<PriceOffer[]>(itemId ? `/api/items/${itemId}/offers` : `/api/my/offers?tab=${tab}`));
      setError("");
    } catch (e) { setError(e instanceof ApiError ? e.message : "无法连接服务器"); }
  }, [itemId, tab]);
  useEffect(() => {
    let active = true;
    let timer: number;
    async function poll() {
      try {
        const rows = await api.get<PriceOffer[]>(itemId ? `/api/items/${itemId}/offers` : `/api/my/offers?tab=${tab}`);
        if (active) { setOffers(rows); setError(""); }
      } catch (e) { if (active) setError(e instanceof ApiError ? e.message : "无法连接服务器"); }
      finally { if (active) timer = window.setTimeout(poll, 5000); }
    }
    setOffers(null); poll();
    return () => { active = false; window.clearTimeout(timer); };
  }, [load, refresh, itemId, tab]);
  return <section aria-label="议价记录" className="space-y-3">
    {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}
    {!offers && !error && <Skeleton className="h-24" />}
    {offers?.length === 0 && <Empty title="暂无报价" />}
    {offers?.map((offer) => <Card key={offer.id} className="space-y-2" ><div data-offer-id={offer.id} className="space-y-2">
      <div className="flex flex-wrap items-center justify-between gap-2"><p className="font-semibold">{money(offer.amount)}</p><Badge tone={offer.status === "PENDING" ? "amber" : offer.status === "ACCEPTED" ? "emerald" : "slate"}>{labels[offer.status]}</Badge></div>
      <p className="break-words text-sm text-slate-600">买家：{offer.buyerNickname} · 商品 #{offer.itemId}</p>
      <p className="text-xs text-slate-500">有效期至 {when(offer.expiresAt)}</p>
      {!itemId && <Link href={`/items/${offer.itemId}`} className="inline-block text-sm text-indigo-700">查看商品</Link>}
      {offer.orderId && <Link href="/my/orders" className="ml-2 inline-block text-sm text-indigo-700">查看成交订单 #{offer.orderId}</Link>}
      {seller && offer.status === "PENDING" && <div className="flex flex-wrap gap-2">
        <Button size="sm" disabled={busy} onClick={() => run(() => api.post<Order>(`/api/offers/${offer.id}/accept`), "已按报价生成待付款订单", load)}>接受报价</Button>
        <Button size="sm" variant="secondary" disabled={busy} onClick={() => run(() => api.post(`/api/offers/${offer.id}/reject`), "已拒绝报价", load)}>拒绝报价</Button>
      </div>}
    </div></Card>)}
  </section>;
}
