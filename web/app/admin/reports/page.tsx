"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { api, ApiError, type Page, type Report, type ReportAction } from "@/lib/api";
import { ReportDetails, reportActions, reportStatuses } from "@/components/ReportDetails";
import { Button, Card, Field, inputCls, Pager, Skeleton, useAction } from "@/components/ui";

export default function AdminReportsPage() {
  const [status, setStatus] = useState("PENDING"); const [page, setPage] = useState(0);
  const [data, setData] = useState<Page<Report> | null>(null); const [error, setError] = useState("");
  const [selected, setSelected] = useState<number | null>(null); const [upheld, setUpheld] = useState(true);
  const [action, setAction] = useState<ReportAction>("CREDIT"); const [resolution, setResolution] = useState("");
  const { busy, run } = useAction();
  const [detail, setDetail] = useState<Report | null>(null);
  const load = useCallback(async () => { try { setData(await api.get<Page<Report>>(`/api/admin/reports?page=${page}&status=${status}`)); setError(""); } catch (e) { setError(e instanceof ApiError ? e.message : "无法加载举报队列"); } }, [page, status]);
  useEffect(() => { setData(null); load(); }, [load]);
  return <div className="min-w-0 space-y-5"><div className="flex flex-wrap items-center justify-between gap-3"><h1 className="text-2xl font-bold">举报处理</h1><Link href="/admin/appeals" className="text-sm text-indigo-700">申诉处理</Link></div>
    <p className="text-sm text-slate-600">三个不同用户举报同一对象时提高优先级。举报成立均扣信用 10 分；下架仅适用于在售商品，隐藏仅适用于已通过审核的私信，不影响已付款订单。不提供封号或禁言处罚。</p>
    <Field label="举报状态"><select aria-label="举报状态" className={inputCls} value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); setSelected(null); }}>{Object.entries(reportStatuses).map(([v, label]) => <option key={v} value={v}>{label}</option>)}</select></Field>
    {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}{!data && !error && <Skeleton className="h-40" />}{data?.content.length === 0 && <p className="text-sm text-slate-500">暂无举报</p>}
    {data?.content.map((r) => <Card key={r.id} className="min-w-0 space-y-4"><div data-report-id={r.id}><ReportDetails report={r} /></div>
      <Button variant="secondary" disabled={busy} onClick={() => run(async () => { setDetail(await api.get<Report>(`/api/reports/${r.id}`)); }, "举报详情已加载")}>查看举报详情</Button>
      {r.status === "PENDING" && (selected !== r.id ? <Button onClick={() => { setSelected(r.id); setResolution(""); setUpheld(true); setAction("CREDIT"); }}>处理举报</Button> : <form className="space-y-3 border-t border-slate-100 pt-4" onSubmit={(e) => { e.preventDefault(); run(() => api.post(`/api/admin/reports/${r.id}/resolve`, { upheld, action: upheld ? action : "NONE", resolution: resolution.trim() }), "举报已处理", () => { setSelected(null); load(); }); }}>
        <Field label="处理结论"><select aria-label="处理结论" className={inputCls} value={upheld ? "yes" : "no"} onChange={(e) => setUpheld(e.target.value === "yes")}><option value="yes">举报成立（信用 -10）</option><option value="no">驳回举报（不扣分）</option></select></Field>
        {upheld && <Field label="处罚措施"><select aria-label="处罚措施" className={inputCls} value={action} onChange={(e) => setAction(e.target.value as ReportAction)}><option value="CREDIT">{reportActions.CREDIT}</option>{r.targetType === "ITEM" && <option value="OFF_SHELF">{reportActions.OFF_SHELF}</option>}{r.targetType === "MESSAGE" && <option value="HIDE_MESSAGE">{reportActions.HIDE_MESSAGE}</option>}</select></Field>}
        <Field label="处理说明（必填）"><textarea aria-label="处理说明" className={inputCls} required rows={3} maxLength={1000} value={resolution} onChange={(e) => setResolution(e.target.value)} /></Field>
        <div className="flex flex-wrap gap-2"><Button type="submit" variant={upheld ? "danger" : "primary"} disabled={busy || !resolution.trim()}>确认处理举报</Button><Button type="button" variant="secondary" onClick={() => setSelected(null)}>取消</Button></div>
      </form>)}
    </Card>)}{data && <Pager page={page} totalPages={data.totalPages} onPage={setPage} />}
    {detail && <section aria-label="举报详情" className="fixed inset-y-0 right-0 z-40 w-full max-w-lg overflow-y-auto border-l border-slate-200 bg-white p-4 shadow-xl sm:p-6"><div className="mb-4 flex items-center justify-between gap-3"><h2 className="text-lg font-bold">举报详情 #{detail.id}</h2><Button autoFocus variant="secondary" onClick={() => setDetail(null)}>关闭详情</Button></div><ReportDetails report={detail} />{detail.targetContent && <div className="mt-4"><h3 className="font-medium">被举报内容</h3><p className="mt-2 whitespace-pre-wrap break-words text-sm">{detail.targetContent}</p></div>}</section>}
  </div>;
}
