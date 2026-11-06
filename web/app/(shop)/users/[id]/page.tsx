"use client";

import Link from "next/link";
import { use, useEffect, useState } from "react";
import { api, ApiError, when, type CreditProfile, type OrderReview } from "@/lib/api";
import { useSession } from "@/components/session";
import { Card, Skeleton } from "@/components/ui";
import { ReviewList } from "@/components/ReviewList";

const reasons: Record<string, string> = { ORDER_COMPLETED: "交易完成", ORDER_CANCELLED: "买家主动取消（记录）", CANCELLATION_STREAK: "连续三次主动取消", REPORT_VIOLATION: "举报违规处罚", APPEAL_RESTORE: "申诉通过补偿" };
export default function UserPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = use(params); const { me } = useSession();
  const [profile, setProfile] = useState<CreditProfile | null>(null);
  const [reviews, setReviews] = useState<OrderReview[]>([]); const [error, setError] = useState("");
  useEffect(() => { setProfile(null); setError(""); Promise.all([api.get<CreditProfile>(`/api/users/${id}/credit`), api.get<OrderReview[]>(`/api/users/${id}/reviews`)]).then(([p, r]) => { setProfile(p); setReviews(r); }).catch((e) => setError(e instanceof ApiError ? e.message : "无法加载用户信息")); }, [id]);
  return <div className="mx-auto max-w-3xl space-y-5">
    <h1 className="text-2xl font-bold">用户信用与评价</h1>
    {error && <p role="alert" className="text-rose-700">{error}</p>}{!profile && !error && <Skeleton className="h-40" />}
    {profile && <><Card className="space-y-3"><h2 className="break-words text-xl font-semibold">{profile.nickname}</h2><p className="text-sm">信用分 <strong data-credit-score className="text-3xl text-indigo-700">{profile.score}</strong></p><p className="text-xs text-slate-500">基础分 100，依据信用事件累计；不公开举报理由或私密证据。</p>{me && me.id !== profile.userId && me.role === "USER" && <Link href={`/reports/new?targetType=USER&targetId=${id}`} className="inline-block text-sm text-rose-700">举报用户</Link>}</Card>
      <section className="space-y-3"><h2 className="text-lg font-semibold">信用记录</h2>{profile.events.length === 0 && <p className="text-sm text-slate-500">暂无信用变动</p>}{profile.events.map((event) => <Card key={event.id} className="min-w-0 text-sm"><div className="flex flex-wrap justify-between gap-2"><p>{reasons[event.reasonCode] ?? event.reasonCode}</p><strong className={event.delta < 0 ? "text-rose-700" : "text-emerald-700"}>{event.delta > 0 ? "+" : ""}{event.delta}</strong></div><p className="mt-1 break-words text-xs text-slate-500">关联编号 #{event.refId} · {when(event.createdAt)}</p></Card>)}</section>
      <section className="space-y-3"><h2 className="text-lg font-semibold">公开评价</h2><p className="text-xs text-slate-500">仅展示已双盲解锁且审核通过的评价。</p><ReviewList reviews={reviews} /></section></>}
  </div>;
}
