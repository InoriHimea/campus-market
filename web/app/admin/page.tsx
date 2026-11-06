"use client";

import { useEffect, useState } from "react";
import { api, ApiError, money, when, type Dashboard } from "@/lib/api";
import { BarList, TrendChart } from "@/components/Charts";
import { Card, Skeleton } from "@/components/ui";
import { useSession } from "@/components/session";
import { hasPermission } from "@/lib/api";

const ORDER_LABEL: Record<string, string> = { PENDING_PAYMENT: "待付款", PAID: "已付款", COMPLETED: "已完成", CANCELLED: "已取消", REFUNDED: "已退款" };
const ITEM_LABEL: Record<string, string> = { DRAFT: "草稿", PENDING: "待审核", ON_SALE: "在售", LOCKED: "交易中", SOLD: "已售出", OFF_SHELF: "已下架", REJECTED: "审核驳回" };

const ORDER_COLOR: Record<string, string> = { PENDING_PAYMENT: "#c58b2a", PAID: "#4c83cf", COMPLETED: "#21956d", CANCELLED: "#8793a3", REFUNDED: "#8973c9" };
const ITEM_COLOR: Record<string, string> = { DRAFT: "#94a3b8", PENDING: "#c58b2a", ON_SALE: "#21956d", LOCKED: "#4c83cf", SOLD: "#2597a0", OFF_SHELF: "#8793a3", REJECTED: "#cc6370" };
const CATEGORY_COLOR: Record<string, string> = { "生活用品": "#2597a0", "运动器材": "#dd8a48", "教材书籍": "#4c83cf", "数码电子": "#8973c9", "服饰鞋包": "#c96f98", "其他": "#8793a3" };

export default function Dashboard() {
  const { me } = useSession();
  const [d, setD] = useState<Dashboard | null>(null);
  const [err, setErr] = useState<string | null>(null);
  useEffect(() => { api.get<Dashboard>("/api/admin/dashboard").then(setD).catch((e) => setErr(e instanceof ApiError ? e.message : "无法连接服务器")); }, []);

  if (err) return <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-4 text-sm text-rose-700">{err}</p>;
  if (!d) return <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3" aria-label="正在加载仪表盘" aria-busy="true">{[0, 1, 2, 3, 4, 5].map((i) => <Skeleton key={i} className="h-28" />)}</div>;

  const k = d.kpi;
  const reconciled = Math.abs(k.escrowBalance - k.heldAmount) < 0.005;
  const cards = [
    { label: "成交额", value: money(k.turnover), hint: `${k.completedOrders} 笔已完成订单`, alert: false },
    { label: "已付款金额", value: money(k.paidAmount), hint: "已付款 + 已完成", alert: false },
    { label: "订单总数", value: String(k.orders), hint: `支付成功 ${k.paymentSucceeded} / 失败 ${k.paymentFailed}`, alert: false },
    { label: "待审核商品", value: String(k.pendingItems), hint: `在售 ${k.onSaleItems} 件 · 用户 ${k.users}`, alert: false },
    { label: "担保户余额", value: money(k.escrowBalance), hint: reconciled ? `与已付款订单 ${money(k.heldAmount)} 对账一致` : `与已付款订单 ${money(k.heldAmount)} 不一致，请查账本`, alert: !reconciled },
    { label: "退款", value: money(k.refundedAmount), hint: `${k.refundedOrders} 笔已退款订单`, alert: false },
  ];

  return (
    <div className="admin-dashboard space-y-5">
      <div className="border-b border-slate-200 pb-4">
        <p className="mb-1 text-xs font-medium text-[var(--brand)]">工作概览</p>
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h1 className="text-2xl font-semibold tracking-tight text-slate-900">仪表盘</h1>
          <details className="relative">
            <summary className="cursor-pointer rounded-lg border border-slate-200 bg-white/80 px-3 py-1.5 text-sm text-slate-600 hover:text-[var(--brand)]">指标说明</summary>
            <div className="absolute right-0 top-full z-20 mt-2 w-80 max-w-[calc(100vw-3rem)] rounded-xl border border-slate-200 bg-white p-4 text-sm leading-6 text-slate-600 shadow-lg">
              <p className="mb-2 font-semibold text-slate-900">统计口径</p>
              <ul className="list-disc space-y-2 pl-4">
                <li>成交额只计已完成订单；退款金额只计已退款订单。</li>
                <li>担保户余额来自复式账本，在担保金额来自已付款订单；两者不一致时，指标卡显示红色提示。</li>
                <li>订单趋势按创建日与完成日分别统计，无订单的日期显示0。</li>
                <li>数据由数据库聚合查询得出，不使用应用层估算。</li>
              </ul>
            </div>
          </details>
        </div>
        <p className="mt-2 text-sm text-slate-500">查看校园交易、商品审核与资金对账情况。</p>
      </div>
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
        {cards.map((c) => (
          <div key={c.label} className={`min-w-0 rounded-lg border p-4 ${c.alert ? "border-rose-300 bg-rose-50" : "border-slate-200 bg-white"}`}>
            <p className="text-xs font-medium text-slate-500">{c.label}</p>
            <p className={`mt-2 break-words text-2xl font-semibold tabular-nums tracking-tight ${c.alert ? "text-rose-700" : "text-slate-900"}`}>{c.value}</p>
            <p className={`mt-2 text-xs leading-5 ${c.alert ? "text-rose-700" : "text-slate-500"}`}>{c.hint}</p>
          </div>
        ))}
      </div>

      <div className="grid gap-4 xl:grid-cols-3">
        <Card className="min-w-0 xl:col-span-2">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
            <h2 className="font-semibold text-slate-900">近 {d.trend.length} 天订单趋势</h2>
            <div className="flex gap-4 text-xs text-slate-500">
              <span className="flex items-center gap-1"><i className="h-2 w-2 rounded-full bg-[#4c83cf]" />新订单</span>
              <span className="flex items-center gap-1"><i className="h-2 w-2 rounded-full bg-[var(--brand)]" />完成订单</span>
            </div>
          </div>
          <TrendChart data={d.trend} />
        </Card>
        <Card>
          <h2 className="mb-3 font-semibold text-slate-900">在售商品最多的分类</h2>
          <BarList items={d.topCategories.map((c) => ({ label: c.name, value: c.count, color: CATEGORY_COLOR[c.name] ?? "#64748b" }))} />
        </Card>
      </div>

      <div className="grid gap-4 md:grid-cols-2">
        <Card><h2 className="mb-3 font-semibold text-slate-900">订单状态分布</h2><BarList items={Object.entries(d.orderStatus).map(([c, v]) => ({ label: ORDER_LABEL[c] ?? c, value: v, color: ORDER_COLOR[c] ?? "#64748b" }))} /></Card>
        <Card><h2 className="mb-3 font-semibold text-slate-900">商品状态分布</h2><BarList items={Object.entries(d.itemStatus).map(([c, v]) => ({ label: ITEM_LABEL[c] ?? c, value: v, color: ITEM_COLOR[c] ?? "#64748b" }))} /></Card>
      </div>

      {hasPermission(me, "AUDIT") && <Card className="overflow-x-auto">
        <div className="mb-4 border-b border-slate-200 pb-3"><h2 className="font-semibold text-slate-900">最近管理操作</h2><p className="mt-1 text-xs text-slate-500">保留操作人、对象与说明，便于追溯管理记录。</p></div>
        <table className="admin-audit-table w-full text-left text-sm" data-stack>
          <thead className="text-xs text-slate-500"><tr><th className="pb-2 font-medium">时间</th><th className="pb-2 font-medium">操作人</th><th className="pb-2 font-medium">动作</th><th className="pb-2 font-medium">对象</th><th className="pb-2 font-medium">说明</th></tr></thead>
          <tbody className="divide-y divide-slate-100">
            {d.recentAudits.map((a, i) => (
              <tr key={i} className="md:border-0">
                <td className="py-2 text-slate-500 max-md:px-0" data-label="时间">{when(a.at)}</td>
                <td className="max-md:px-0" data-label="操作人">{a.operator}</td>
                <td className="max-md:px-0" data-label="动作"><code className="rounded bg-slate-100 px-1.5 py-0.5 text-xs">{a.action}</code></td>
                <td className="max-md:px-0" data-label="对象">{a.targetType}{a.targetId != null && ` #${a.targetId}`}</td>
                <td className="text-slate-500 max-md:px-0" data-label="说明" data-block>{a.detail}</td>
              </tr>
            ))}
            {d.recentAudits.length === 0 && <tr><td colSpan={5} className="py-4 text-slate-400">暂无审计记录</td></tr>}
          </tbody>
        </table>
      </Card>}
    </div>
  );
}
