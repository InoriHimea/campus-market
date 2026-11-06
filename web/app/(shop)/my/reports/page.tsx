"use client";

import { useCallback, useEffect, useState } from "react";
import { api, ApiError, type Report } from "@/lib/api";
import { RequireLogin } from "@/components/RequireLogin";
import { ReportDetails } from "@/components/ReportDetails";
import { Button, Card, Field, inputCls, Skeleton, useAction } from "@/components/ui";

export default function MyReportsPage() {
  const [tab, setTab] = useState<"reports" | "penalties">("reports");
  const [rows, setRows] = useState<Report[] | null>(null); const [error, setError] = useState("");
  const [appealing, setAppealing] = useState<number | null>(null); const [content, setContent] = useState("");
  const { busy, run } = useAction();
  const load = useCallback(async () => { try { setRows(await api.get<Report[]>(`/api/my/${tab}`)); setError(""); } catch (e) { setError(e instanceof ApiError ? e.message : "无法加载举报记录"); } }, [tab]);
  useEffect(() => { setRows(null); setAppealing(null); load(); }, [load]);
  return <RequireLogin><div className="mx-auto max-w-3xl space-y-5"><h1 className="text-2xl font-bold">举报与申诉</h1>
    <div role="tablist" aria-label="举报记录" className="flex flex-wrap gap-2">{(["reports", "penalties"] as const).map((t) => <button key={t} role="tab" aria-selected={tab === t} className={`rounded-lg px-4 py-2 text-sm ${tab === t ? "bg-indigo-100 text-indigo-800" : "bg-white text-slate-600"}`} onClick={() => setTab(t)}>{t === "reports" ? "我提交的举报" : "我收到的处罚"}</button>)}</div>
    {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}{!rows && !error && <Skeleton className="h-40" />}
    {rows?.length === 0 && <p className="text-sm text-slate-500">暂无记录</p>}
    {rows?.map((r) => <Card key={r.id} className="min-w-0 space-y-4"><div data-report-id={r.id}><ReportDetails report={r} /></div>
      {tab === "penalties" && r.status === "UPHELD" && !r.appeal && <>{appealing !== r.id ? <Button variant="secondary" onClick={() => { setAppealing(r.id); setContent(""); }}>提交申诉</Button> : <form className="space-y-3" onSubmit={(e) => { e.preventDefault(); run(() => api.post(`/api/reports/${r.id}/appeals`, { content: content.trim() }), "申诉已提交，等待管理员处理", () => { setAppealing(null); load(); }); }}>
        <Field label="申诉理由"><textarea aria-label="申诉理由" className={inputCls} required maxLength={1000} rows={4} value={content} onChange={(e) => setContent(e.target.value)} /></Field><p className="text-xs text-slate-500">每条处罚仅能申诉一次。通过后追加信用补偿记录；商品或消息仅在可安全恢复时恢复。</p>
        <div className="flex gap-2"><Button type="submit" disabled={busy || !content.trim()}>确认提交申诉</Button><Button variant="secondary" type="button" onClick={() => setAppealing(null)}>取消</Button></div>
      </form>}</>}
    </Card>)}
  </div></RequireLogin>;
}
