"use client";

import Link from "next/link";
import { use, useCallback, useEffect, useState } from "react";
import { api, ApiError, type OrderReview, type ModerationHit } from "@/lib/api";
import { RequireLogin } from "@/components/RequireLogin";
import { useSession } from "@/components/session";
import { Button, Card, Field, inputCls, Skeleton } from "@/components/ui";
import { ModerationEvidence } from "@/components/ModerationEvidence";
import { ReviewList } from "@/components/ReviewList";

function OrderReviews({ id }: { id: string }) {
  const { me } = useSession();
  const [reviews, setReviews] = useState<OrderReview[] | null>(null);
  const [rating, setRating] = useState("5");
  const [tags, setTags] = useState("");
  const [content, setContent] = useState("");
  const [error, setError] = useState("");
  const [hits, setHits] = useState<ModerationHit[]>([]);
  const [busy, setBusy] = useState(false);
  const load = useCallback(async () => {
    try { setReviews(await api.get<OrderReview[]>(`/api/orders/${id}/reviews`)); setError(""); }
    catch (e) { setError(e instanceof ApiError ? e.message : "无法加载评价"); }
  }, [id]);
  useEffect(() => { setReviews(null); load(); }, [load]);
  const own = reviews?.find((r) => r.fromUserId === me?.id);
  async function submit(e: React.FormEvent) {
    e.preventDefault(); if (busy) return; setBusy(true); setError(""); setHits([]);
    try {
      await api.post(`/api/orders/${id}/reviews`, { rating: Number(rating), tags: [...new Set(tags.split(/[，,]/).map((t) => t.trim()).filter(Boolean))], content: content.trim() });
      await load();
    } catch (e) { setError(e instanceof ApiError ? e.message : "提交失败"); if (e instanceof ApiError) setHits(e.hits); }
    finally { setBusy(false); }
  }
  return <div className="mx-auto max-w-2xl space-y-5">
    <h1 className="text-2xl font-bold">订单评价 #{id}</h1><Link href="/my/orders" className="inline-block text-sm text-indigo-700">返回我的订单</Link>
    <p className="rounded-xl bg-indigo-50 p-4 text-sm text-indigo-900">仅已完成订单的双方可评价，每人一次、不可修改。双方提交后同时解锁；单方提交则在提交 7 天后解锁。需人工审核的评价还须审核通过。解锁前无法查看对方的内容、评分或标签。</p>
    {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}<ModerationEvidence hits={hits} />
    {!reviews && !error && <Skeleton className="h-40" />}
    {reviews && !own && <Card><form onSubmit={submit} className="space-y-4">
      <Field label="评分"><select aria-label="评分" className={inputCls} value={rating} onChange={(e) => setRating(e.target.value)}>{[5, 4, 3, 2, 1].map((n) => <option key={n} value={n}>{n} 分</option>)}</select></Field>
      <Field label="评价标签（逗号分隔，可选）"><input aria-label="评价标签" className={inputCls} value={tags} onChange={(e) => setTags(e.target.value)} maxLength={200} /></Field>
      <Field label="评价内容"><textarea aria-label="评价内容" className={inputCls} rows={4} required maxLength={1000} value={content} onChange={(e) => setContent(e.target.value)} /></Field>
      <Button type="submit" disabled={busy || !content.trim()}>{busy ? "提交中…" : "提交评价"}</Button>
    </form></Card>}
    {own && <p role="status" className="text-sm text-emerald-700">评价已提交，不可修改。未解锁或未审核通过不代表已公开。</p>}
    {reviews && <><div className="flex items-center justify-between gap-2"><h2 className="font-semibold">当前可见评价</h2><Button variant="secondary" size="sm" onClick={load}>刷新评价</Button></div><ReviewList reviews={reviews} ownId={me?.id} />{own && <Link href={`/users/${own.toUserId}`} className="inline-block text-sm text-indigo-700">对方信用与公开评价</Link>}</>}
  </div>;
}
export default function ReviewPage({ params }: { params: Promise<{ id: string }> }) { const { id } = use(params); return <RequireLogin><OrderReviews id={id} /></RequireLogin>; }
