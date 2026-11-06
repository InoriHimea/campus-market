"use client";

import Link from "next/link";
import { when, type Report } from "@/lib/api";
import { Badge } from "@/components/ui";

export const reportStatuses: Record<string, string> = { PENDING: "待处理", DISMISSED: "已驳回", UPHELD: "举报成立", REVERSED: "申诉撤销" };
export const appealStatuses: Record<string, string> = { PENDING: "待处理", APPROVED: "已通过", REJECTED: "已驳回" };
export const reportActions: Record<string, string> = { NONE: "不采取处置", CREDIT: "仅扣信用分", OFF_SHELF: "扣分并下架商品", HIDE_MESSAGE: "扣分并隐藏私信" };
export function ReportDetails({ report: r }: { report: Report }) {
  return <div className="min-w-0 space-y-3 text-sm">
    <div className="flex flex-wrap gap-2"><Badge>举报 #{r.id}</Badge><Badge tone={r.status === "PENDING" ? "amber" : "slate"}>{reportStatuses[r.status]}</Badge><Badge tone={r.priority === "HIGH" ? "rose" : "slate"}>{r.priority === "HIGH" ? "高优先级 · 多人举报" : "普通优先级"}</Badge></div>
    <p>对象：{r.targetType} #{r.targetId} · <Link className="text-indigo-700" href={`/users/${r.targetUserId}`}>查看被举报用户信用</Link></p>
    <p className="break-words">举报人：{r.reporterNickname}</p>
    <p className="whitespace-pre-wrap break-words [overflow-wrap:anywhere]">举报理由：{r.reason}</p>
    {r.targetContent && <p className="whitespace-pre-wrap break-words rounded-lg bg-slate-50 p-3 [overflow-wrap:anywhere]">被举报内容：{r.targetContent}</p>}
    {r.evidenceUrl && <a href={r.evidenceUrl} target="_blank" rel="noreferrer" className="inline-block text-indigo-700">查看私密证据（仅授权人员可见）</a>}
    <p className="text-xs text-slate-500">提交 {when(r.createdAt)} · 处理 {when(r.handledAt)}</p>
    {r.resolution && <p className="whitespace-pre-wrap break-words">处理说明：{r.resolution}</p>}
    {r.status !== "PENDING" && <p>处置：{reportActions[r.action]}{(r.status === "UPHELD" || r.status === "REVERSED") && "（成立时信用 -10；申诉通过追加 +10）"}</p>}
    {r.appeal && <div className="space-y-2 rounded-lg bg-indigo-50 p-3"><p>申诉 #{r.appeal.id} · {appealStatuses[r.appeal.status]}</p><p className="whitespace-pre-wrap break-words [overflow-wrap:anywhere]">{r.appeal.content}</p>{r.appeal.resolution && <p className="whitespace-pre-wrap break-words">申诉处理：{r.appeal.resolution}</p>}</div>}
  </div>;
}
