"use client";

import Link from "next/link";
import { when, type OrderReview } from "@/lib/api";
import { Badge, Card } from "@/components/ui";

export function ReviewList({ reviews, ownId }: { reviews: OrderReview[]; ownId?: number }) {
  return <div className="space-y-3">{reviews.length === 0 && <p className="text-sm text-slate-500">暂无可见评价</p>}{reviews.map((r) => <Card key={r.id} className="min-w-0 space-y-2">
    <div className="flex flex-wrap items-center gap-2"><Link href={`/users/${r.fromUserId}`} className="text-sm font-medium text-indigo-700">{r.fromNickname}</Link><Badge>{r.rating} / 5 分</Badge>{r.fromUserId === ownId && <Badge>我的评价</Badge>}</div>
    <div className="flex flex-wrap gap-1">{r.tags.map((tag) => <Badge key={tag}>{tag}</Badge>)}</div>
    <p className="whitespace-pre-wrap break-words text-sm [overflow-wrap:anywhere]">{r.content}</p>
    <p className="text-xs text-slate-500">提交于 {when(r.createdAt)} · 双盲解锁时间 {when(r.visibleAt)}</p>
    {r.fromUserId === ownId && r.moderationStatus === "PENDING" && <p className="text-xs text-amber-800">待人工审核，仅自己可见；审核通过且双盲解锁后才公开。</p>}
    {r.fromUserId === ownId && r.moderationStatus === "REJECTED" && <p className="text-xs text-rose-700">审核未通过，不会公开。</p>}
  </Card>)}</div>;
}
