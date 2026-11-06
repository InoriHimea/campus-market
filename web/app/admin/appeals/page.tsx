"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { api, ApiError, when, type Appeal, type Page, type Report } from "@/lib/api";
import { ReportDetails, appealStatuses } from "@/components/ReportDetails";
import { Badge, Button, Card, Field, inputCls, Pager, Skeleton, useAction } from "@/components/ui";

export default function AdminAppealsPage() {
  const [status, setStatus] = useState("PENDING"); const [page, setPage] = useState(0);
  const [data, setData] = useState<Page<Appeal> | null>(null); const [reports, setReports] = useState<Record<number, Report>>({}); const [error, setError] = useState("");
  const [selected, setSelected] = useState<number | null>(null); const [approved, setApproved] = useState(true); const [resolution, setResolution] = useState("");
  const { busy, run } = useAction();
  const load = useCallback(async () => { try {
    const result = await api.get<Page<Appeal>>(`/api/admin/appeals?page=${page}&status=${status}`);
    const details = await Promise.all(result.content.map((a) => api.get<Report>(`/api/reports/${a.reportId}`)));
    setReports(Object.fromEntries(details.map((r) => [r.id, r]))); setData(result); setError("");
  } catch (e) { setError(e instanceof ApiError ? e.message : "无法加载申诉队列"); } }, [page, status]);
  useEffect(() => { setData(null); load(); }, [load]);
  return <div className="min-w-0 space-y-5"><div className="flex flex-wrap items-center justify-between gap-3"><h1 className="text-2xl font-bold">申诉处理</h1><Link href="/admin/reports" className="text-sm text-indigo-700">举报处理</Link></div>
    <p className="text-sm text-slate-600">申诉通过会追加 +10 信用补偿，保留原处罚记录。商品或消息状态已变化、存在其他限制而无法安全恢复时，服务端拒绝本次处理，不能宣称恢复成功。</p>
    <Field label="申诉状态"><select aria-label="申诉状态" className={inputCls} value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); setSelected(null); }}>{Object.entries(appealStatuses).map(([v, label]) => <option key={v} value={v}>{label}</option>)}</select></Field>
    {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}{!data && !error && <Skeleton className="h-40" />}{data?.content.length === 0 && <p className="text-sm text-slate-500">暂无申诉</p>}
    {data?.content.map((a) => <Card key={a.id} className="min-w-0 space-y-4"><div data-appeal-id={a.id} className="space-y-3"><div className="flex flex-wrap gap-2"><Badge>申诉 #{a.id}</Badge><Badge>{appealStatuses[a.status]}</Badge></div><p className="whitespace-pre-wrap break-words text-sm [overflow-wrap:anywhere]">申诉理由：{a.content}</p><p className="text-xs text-slate-500">提交于 {when(a.createdAt)} · 处理于 {when(a.handledAt)}</p>{a.resolution && <p className="break-words text-sm">申诉结论：{a.resolution}</p>}{reports[a.reportId] && <details><summary className="cursor-pointer text-sm text-indigo-700">查看原举报与私密证据</summary><div className="mt-3"><ReportDetails report={reports[a.reportId]} /></div></details>}</div>
      {a.status === "PENDING" && (selected !== a.id ? <Button onClick={() => { setSelected(a.id); setResolution(""); setApproved(true); }}>处理申诉</Button> : <form className="space-y-3" onSubmit={(e) => { e.preventDefault(); run(() => api.post(`/api/admin/appeals/${a.id}/resolve`, { approved, resolution: resolution.trim() }), approved ? "申诉已通过，信用已补偿" : "申诉已驳回", () => { setSelected(null); load(); }); }}>
        <Field label="申诉结论"><select aria-label="申诉结论" className={inputCls} value={approved ? "yes" : "no"} onChange={(e) => setApproved(e.target.value === "yes")}><option value="yes">通过申诉（信用 +10）</option><option value="no">驳回申诉</option></select></Field>
        <Field label="申诉处理说明（必填）"><textarea aria-label="申诉处理说明" className={inputCls} required maxLength={1000} rows={3} value={resolution} onChange={(e) => setResolution(e.target.value)} /></Field><div className="flex gap-2"><Button type="submit" disabled={busy || !resolution.trim()}>确认处理申诉</Button><Button type="button" variant="secondary" onClick={() => setSelected(null)}>取消</Button></div>
      </form>)}
    </Card>)}{data && <Pager page={page} totalPages={data.totalPages} onPage={setPage} />}
  </div>;
}
