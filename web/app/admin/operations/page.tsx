"use client";

import { useEffect, useState } from "react";
import { api, type OperationsReport } from "@/lib/api";
import { Button, Card, inputCls, Skeleton } from "@/components/ui";

const stages = [ ["browse", "列表曝光"], ["detail", "详情浏览"], ["order", "创建订单"], ["payment", "成功付款"] ] as const;
const duration = (seconds: number | null) => seconds == null ? "暂无样本" : `${seconds.toLocaleString("zh-CN", { maximumFractionDigits: 2 })} 秒`;

export default function OperationsPage() {
  const [report, setReport] = useState<OperationsReport | null>(null);
  const [itemId, setItemId] = useState("");
  const [from, setFrom] = useState("");
  const [to, setTo] = useState("");
  const [query, setQuery] = useState("");
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    setBusy(true); setError(""); setReport(null);
    api.get<OperationsReport>(`/api/admin/operations${query ? `?${query}` : ""}`)
      .then((data) => { if (active) setReport(data); })
      .catch((e) => { if (active) setError(e.message); })
      .finally(() => { if (active) setBusy(false); });
    return () => { active = false; };
  }, [query, revision]);

  return <div className="space-y-5">
    <h1 className="text-xl font-bold text-slate-900">运营统计</h1>
    <p className="text-sm text-slate-600">统计事件次数，不是独立访客或同一人群的转化率；详情次数可能超过列表曝光。仅保存事件名称与结构化商品、订单标识，不采集个人信息或浏览指纹。</p>
    <Card>
      <form className="grid items-end gap-3 sm:grid-cols-2 xl:grid-cols-4" onSubmit={(e) => {
        e.preventDefault();
        if (from && to && from >= to) { setError("结束时间必须晚于开始时间"); return; }
        const params = new URLSearchParams();
        if (itemId) params.set("itemId", itemId);
        if (from) params.set("from", from.length === 16 ? `${from}:00` : from);
        if (to) params.set("to", to.length === 16 ? `${to}:00` : to);
        setQuery(params.toString()); setRevision((n) => n + 1);
      }}>
        <label className="text-sm">商品 ID<input aria-label="商品 ID" type="number" min="1" step="1" className={inputCls} value={itemId} onChange={(e) => setItemId(e.target.value)} /></label>
        <label className="text-sm">开始时间（含）<input aria-label="开始时间（含）" type="datetime-local" className={inputCls} value={from} onChange={(e) => setFrom(e.target.value)} /></label>
        <label className="text-sm">结束时间（不含）<input aria-label="结束时间（不含）" type="datetime-local" className={inputCls} value={to} onChange={(e) => setTo(e.target.value)} /></label>
        <Button type="submit" disabled={busy}>查询统计</Button>
      </form>
      <p className="mt-3 text-xs text-slate-500">时间使用系统本地时间；事件按发生时间筛选，审核耗时按审核完成时间筛选。留空表示不限制。</p>
    </Card>
    {error && <p role="alert" className="rounded-xl bg-rose-50 p-4 text-sm text-rose-700">{error}</p>}
    {busy && <Skeleton className="h-40" />}
    {report && <>
      {!report.enabled && <p role="status" className="rounded-xl bg-amber-50 p-4 text-sm text-amber-900">运营事件采集已停用（ANALYTICS_ENABLED=false），不会写入新事件。下列数据仅以服务端查询结果为准，不表示采集仍在运行。</p>}
      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        {stages.map(([key, label]) => <Card key={key}><h2 className="text-sm text-slate-500">{label}</h2><p data-testid={`operations-${key}`} className="mt-2 text-2xl font-semibold">{report.totals[key]}</p></Card>)}
      </div>
      {Object.values(report.totals).every((value) => value === 0) && <p role="status" className="text-sm text-slate-500">当前筛选范围暂无运营事件。</p>}
      <Card className="overflow-x-auto !p-0">
        <h2 className="px-4 pt-4 font-semibold">商品统计（最多显示前 100 个商品）</h2>
        <p className="px-4 py-2 text-xs text-slate-500">上方汇总覆盖全部符合筛选的事件，不仅是下方最多 100 行。</p>
        <table className="w-full text-left text-sm" data-stack><thead className="bg-slate-50 text-xs text-slate-500"><tr><th className="px-4 py-3">商品</th>{stages.map(([key, label]) => <th key={key} className="px-4 py-3">{label}</th>)}</tr></thead>
          <tbody className="divide-y divide-slate-100">{report.items.map((item) => <tr key={item.itemId}><td className="px-4 py-3" data-label="商品">#{item.itemId} {item.title}</td>{stages.map(([key, label]) => <td key={key} className="px-4 py-3" data-label={label}>{item[key]}</td>)}</tr>)}</tbody>
        </table>
        {report.items.length === 0 && <p className="p-4 text-sm text-slate-500">暂无商品统计</p>}
      </Card>
      <Card>
        <h2 className="font-semibold">审核耗时</h2>
        <p className="mt-2 text-xs text-slate-500">仅计人工审核 APPROVED / REJECTED；排除已被新版本替代的 SUPERSEDED。耗时为提交至审核完成的秒数，不代表当前排队等待时间。</p>
        <dl className="mt-4 grid gap-4 sm:grid-cols-3"><div><dt>样本数</dt><dd data-testid="review-count">{report.review.count}</dd></div><div><dt>P50（中位数）</dt><dd data-testid="review-p50">{duration(report.review.p50Seconds)}</dd></div><div><dt>P90</dt><dd data-testid="review-p90">{duration(report.review.p90Seconds)}</dd></div></dl>
      </Card>
      <Card>
        <h2 className="font-semibold">通知通道</h2>
        <ul className="mt-3 space-y-2 text-sm"><li>站内通知：{report.notifications.inApp ? "已实现" : "未启用"}</li><li>真实邮件：{report.notifications.email ? "已实现" : "未实现"}</li><li>真实短信：{report.notifications.sms ? "已实现" : "未实现"}</li></ul>
        <p className="mt-3 text-xs text-slate-500">{report.notifications.note}</p>
      </Card>
    </>}
  </div>;
}
