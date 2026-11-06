"use client";

import { useEffect, useState } from "react";
import { api, money, when, type LedgerView } from "@/lib/api";
import { Badge, Card, Skeleton } from "@/components/ui";

const KIND: Record<string, string> = { PAYMENT: "付款入担保", RELEASE: "放款给卖家", REFUND: "退款回渠道" };

export default function LedgerPage() {
  const [v, setV] = useState<LedgerView | null>(null);
  useEffect(() => { api.get<LedgerView>("/api/admin/ledger").then(setV); }, []);
  if (!v) return <Skeleton className="h-64" />;

  const cards = [
    { label: "担保户余额", value: v.escrow, hint: "已付款、尚未完成或退款的订单金额之和" },
    { label: "已放款给卖家", value: v.sellers, hint: "所有卖家户余额之和" },
    { label: "渠道户余额", value: v.channel, hint: "负数表示渠道净流出（买家付出的钱）" },
    { label: "全账本分录之和", value: v.grandTotal, hint: v.balanced ? "平衡" : "不平衡，需排查" },
  ];
  return (
    <div className="space-y-5">
      <h1 className="text-xl font-bold text-slate-900">担保账本</h1>
      <p className="rounded-xl bg-indigo-50 px-4 py-2.5 text-xs text-indigo-800">账本记录的是<b>系统内的资金流向</b>，渠道是模拟的，不是真实清算。每笔账务由两条符号相反的分录组成，分录之和恒为 0；账本只追加、不可修改，这两条由数据库触发器强制。</p>
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {cards.map((c) => (
          <Card key={c.label}>
            <p className="text-xs text-slate-500">{c.label}</p>
            <p className="mt-1 text-2xl font-bold text-slate-900">{money(c.value)}</p>
            <p className={`mt-1 text-xs ${c.label.startsWith("全账本") ? (v.balanced ? "text-emerald-600" : "text-rose-600") : "text-slate-400"}`}>{c.hint}</p>
          </Card>
        ))}
      </div>
      <Card className="overflow-x-auto !p-0">
        <table className="w-full text-left text-sm" data-stack>
          <thead className="bg-slate-50 text-xs text-slate-500"><tr>{["账务", "类型", "订单", "分录", "时间"].map((h) => <th key={h} className="px-4 py-3 font-medium">{h}</th>)}</tr></thead>
          <tbody className="divide-y divide-slate-100">
            {v.txns.map((t) => (
              <tr key={t.id}>
                <td className="px-4 py-3 text-slate-400" data-label="账务">#{t.id}</td>
                <td className="px-4 py-3" data-label="类型"><Badge tone={t.kind === "REFUND" ? "rose" : t.kind === "RELEASE" ? "emerald" : "indigo"}>{KIND[t.kind] ?? t.kind}</Badge></td>
                <td className="px-4 py-3" data-label="订单">#{t.orderId}</td>
                <td className="px-4 py-3 font-mono text-xs" data-label="分录" data-block>
                  {t.entries.map((e) => <div key={e.account}>{e.account} <span className={e.amount > 0 ? "text-emerald-600" : "text-rose-600"}>{e.amount > 0 ? "+" : ""}{e.amount.toFixed(2)}</span></div>)}
                </td>
                <td className="px-4 py-3 text-slate-500" data-label="时间">{when(t.createdAt)}</td>
              </tr>
            ))}
            {v.txns.length === 0 && <tr><td colSpan={5} className="px-4 py-6 text-center text-slate-400">暂无账务</td></tr>}
          </tbody>
        </table>
      </Card>
    </div>
  );
}
