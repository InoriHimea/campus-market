"use client";

import { useEffect, useState } from "react";
import { api, ApiError, money, when, type Dashboard } from "@/lib/api";
import { BarList, TrendChart } from "@/components/Charts";
import { Card, Skeleton } from "@/components/ui";
import { useSession } from "@/components/session";
import { hasPermission } from "@/lib/api";

const ORDER_LABEL: Record<string, string> = { PENDING_PAYMENT: "待付款", PAID: "已付款", COMPLETED: "已完成", CANCELLED: "已取消", REFUNDED: "已退款" };
const ITEM_LABEL: Record<string, string> = { PENDING: "待审核", ON_SALE: "在售", LOCKED: "交易中", SOLD: "已售出", OFF_SHELF: "已下架", REJECTED: "审核驳回" };

export default function Dashboard() {
  const { me } = useSession();
  const [d, setD] = useState<Dashboard | null>(null);
  const [err, setErr] = useState<string | null>(null);
  useEffect(() => { api.get<Dashboard>("/api/admin/dashboard").then(setD).catch((e) => setErr(e instanceof ApiError ? e.message : "无法连接服务器")); }, []);

  if (err) return <p className="rounded-xl bg-rose-50 p-4 text-sm text-rose-700">{err}</p>;
  if (!d) return <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">{[0, 1, 2, 3].map((i) => <Skeleton key={i} className="h-28" />)}</div>;

  const k = d.kpi;
  const reconciled = Math.abs(k.escrowBalance - k.heldAmount) < 0.005;
  const cards = [
    { label: "成交额", value: money(k.turnover), hint: `${k.completedOrders} 笔已完成订单`, grad: "from-indigo-500 to-violet-500" },
    { label: "已付款金额", value: money(k.paidAmount), hint: "已付款 + 已完成", grad: "from-emerald-500 to-teal-500" },
    { label: "订单总数", value: String(k.orders), hint: `支付成功 ${k.paymentSucceeded} / 失败 ${k.paymentFailed}`, grad: "from-sky-500 to-cyan-500" },
    { label: "待审核商品", value: String(k.pendingItems), hint: `在售 ${k.onSaleItems} 件 · 用户 ${k.users}`, grad: "from-amber-500 to-orange-500" },
    { label: "担保户余额", value: money(k.escrowBalance), hint: reconciled ? `与已付款订单 ${money(k.heldAmount)} 对账一致` : `与已付款订单 ${money(k.heldAmount)} 不一致，请查账本`, grad: reconciled ? "from-teal-600 to-emerald-600" : "from-rose-600 to-red-600" },
    { label: "退款", value: money(k.refundedAmount), hint: `${k.refundedOrders} 笔已退款订单`, grad: "from-slate-600 to-slate-700" },
  ];

  return (
    <div className="space-y-6">
      <h1 className="text-xl font-bold text-slate-900">仪表盘</h1>
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
        {cards.map((c) => (
          <div key={c.label} className={`rounded-2xl bg-gradient-to-br ${c.grad} p-5 text-white shadow-sm`}>
            <p className="text-xs text-white/80">{c.label}</p>
            <p className="mt-1 text-2xl font-bold">{c.value}</p>
            <p className="mt-1 text-xs text-white/75">{c.hint}</p>
          </div>
        ))}
      </div>

      <div className="grid gap-4 xl:grid-cols-3">
        <Card className="xl:col-span-2">
          <div className="mb-2 flex items-center justify-between">
            <h2 className="font-semibold text-slate-900">近 {d.trend.length} 天订单趋势</h2>
            <div className="flex gap-4 text-xs text-slate-500">
              <span className="flex items-center gap-1"><i className="h-2 w-2 rounded-full bg-indigo-500" />新订单</span>
              <span className="flex items-center gap-1"><i className="h-2 w-2 rounded-full bg-emerald-500" />完成订单</span>
            </div>
          </div>
          <TrendChart data={d.trend} />
        </Card>
        <Card>
          <h2 className="mb-3 font-semibold text-slate-900">在售商品最多的分类</h2>
          <BarList items={d.topCategories.map((c) => ({ label: c.name, value: c.count }))} />
        </Card>
      </div>

      <div className="grid gap-4 md:grid-cols-3">
        <Card><h2 className="mb-3 font-semibold text-slate-900">订单状态分布</h2><BarList items={Object.entries(d.orderStatus).map(([c, v]) => ({ label: ORDER_LABEL[c] ?? c, value: v }))} /></Card>
        <Card><h2 className="mb-3 font-semibold text-slate-900">商品状态分布</h2><BarList items={Object.entries(d.itemStatus).map(([c, v]) => ({ label: ITEM_LABEL[c] ?? c, value: v }))} /></Card>
        <Card>
          <h2 className="mb-2 font-semibold text-slate-900">数据口径</h2>
          <p className="text-sm leading-relaxed text-slate-500">成交额只计已完成订单；担保户余额取自复式账本，在担保订单金额取自订单表，两条独立查询应当相等，不等时卡片变红；退款金额只计已退款订单。趋势按订单的创建日与完成日归日，没有订单的日子显示 0。所有数字均由数据库聚合查询直接给出，没有应用层估算。</p>
        </Card>
      </div>

      {hasPermission(me, "AUDIT") && <Card className="overflow-x-auto">
        <h2 className="mb-3 font-semibold text-slate-900">最近管理操作</h2>
        <table className="w-full text-left text-sm" data-stack>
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
