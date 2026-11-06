"use client";

import { useEffect, useState } from "react";
import { api, when, type AuditRow, type Page } from "@/lib/api";
import { Card, Pager, Skeleton } from "@/components/ui";

export default function AuditPage() {
  const [page, setPage] = useState(0);
  const [data, setData] = useState<Page<AuditRow> | null>(null);
  useEffect(() => { api.get<Page<AuditRow>>(`/api/admin/audit?page=${page}`).then(setData); }, [page]);

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-bold text-slate-900">操作审计</h1>
      {!data && <Skeleton className="h-64" />}
      {data && (
        <Card className="overflow-x-auto !p-0">
          <table className="w-full text-left text-sm" data-stack>
            <thead className="bg-slate-50 text-xs text-slate-500"><tr>{["时间", "操作人", "动作", "对象", "说明"].map((h) => <th key={h} className="px-4 py-3 font-medium">{h}</th>)}</tr></thead>
            <tbody className="divide-y divide-slate-100">
              {data.content.map((a) => (
                <tr key={a.id}>
                  <td className="whitespace-nowrap px-4 py-3 text-slate-500" data-label="时间">{when(a.createdAt)}</td>
                  <td className="px-4 py-3" data-label="操作人">{a.operator}</td>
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
