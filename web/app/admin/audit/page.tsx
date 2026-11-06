"use client";

import { useEffect, useState } from "react";
import { api, when, type AuditRow, type Page } from "@/lib/api";
import { Button, Card, Field, inputCls, Pager, Skeleton } from "@/components/ui";

export default function AuditPage() {
  const [page, setPage] = useState(0);
  const [data, setData] = useState<Page<AuditRow> | null>(null);
  const [filters, setFilters] = useState({ operatorId: "", action: "", from: "", to: "" });
  const [query, setQuery] = useState("");
  const [error, setError] = useState("");
  useEffect(() => {
    let active = true;
    setData(null); setError("");
    api.get<Page<AuditRow>>(`/api/admin/audit?page=${page}&${query}`).then((rows) => { if (active) setData(rows); }).catch((e) => { if (active) setError(e instanceof Error ? e.message : "无法加载审计记录"); });
    return () => { active = false; };
  }, [page, query]);

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-bold text-slate-900">操作审计</h1>
      <Card><form className="grid gap-3 sm:grid-cols-2" onSubmit={(e) => { e.preventDefault(); const params = new URLSearchParams(); for (const [key, value] of Object.entries(filters)) if (value.trim()) params.set(key, value.trim()); setPage(0); setQuery(params.toString()); }}>
        <Field label="操作人 ID"><input aria-label="操作人 ID" className={inputCls} type="number" min="1" step="1" value={filters.operatorId} onChange={(e) => setFilters({ ...filters, operatorId: e.target.value })} /></Field>
        <Field label="动作（精确匹配）"><input aria-label="动作（精确匹配）" className={inputCls} value={filters.action} onChange={(e) => setFilters({ ...filters, action: e.target.value })} /></Field>
        <Field label="起始时间（含，北京时间）"><input aria-label="起始时间" className={`${inputCls} min-w-0`} type="datetime-local" value={filters.from} onChange={(e) => setFilters({ ...filters, from: e.target.value })} /></Field>
        <Field label="截止时间（不含，北京时间）"><input aria-label="截止时间" className={`${inputCls} min-w-0`} type="datetime-local" value={filters.to} onChange={(e) => setFilters({ ...filters, to: e.target.value })} /></Field>
        <div className="flex flex-wrap gap-2"><Button type="submit">筛选审计</Button><Button type="button" variant="secondary" onClick={() => { setFilters({ operatorId: "", action: "", from: "", to: "" }); setQuery(""); setPage(0); }}>重置筛选</Button></div>
      </form></Card>
      {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}
      {!data && !error && <Skeleton className="h-64" />}
      {data && (
        <Card className="overflow-x-auto !p-0">
          <table className="w-full text-left text-sm" data-stack>
            <thead className="bg-slate-50 text-xs text-slate-500"><tr>{["时间", "操作人", "动作", "对象", "说明"].map((h) => <th key={h} className="px-4 py-3 font-medium">{h}</th>)}</tr></thead>
            <tbody className="divide-y divide-slate-100">
              {data.content.map((a) => (
                <tr key={a.id}>
                  <td className="whitespace-nowrap px-4 py-3 text-slate-500" data-label="时间">{when(a.createdAt)}</td>
                  <td className="px-4 py-3" data-label="操作人">{a.operator}{a.operatorId != null && ` #${a.operatorId}`}</td>
                  <td className="px-4 py-3" data-label="动作"><code className="rounded bg-slate-100 px-1.5 py-0.5 text-xs">{a.action}</code></td>
                  <td className="px-4 py-3 text-slate-600" data-label="对象">{a.targetType}{a.targetId != null && ` #${a.targetId}`}</td>
                  <td className="px-4 py-3 text-slate-500" data-label="说明" data-block>{a.detail}</td>
                </tr>
              ))}
              {data.content.length === 0 && <tr><td colSpan={5} className="px-4 py-6 text-center text-slate-400">暂无审计记录</td></tr>}
            </tbody>
          </table>
        </Card>
      )}
      {data && <Pager page={data.page} totalPages={data.totalPages} onPage={setPage} />}
    </div>
  );
}
