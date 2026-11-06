"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { api, img, money, when, type Order } from "@/lib/api";
import { RequireLogin } from "@/components/RequireLogin";
import { useSession } from "@/components/session";
import { Button, Card, Confirm, Empty, inputCls, Skeleton, StatusBadge, useAction } from "@/components/ui";
import { OrderAppointment } from "@/components/OrderAppointment";

interface OrdersResp { tab: string; orders: Order[]; paymentTimeoutMinutes: number }
type Pending = { kind: "cancel" | "confirm" | "refund" | "regen"; order: Order } | null;

const CONFIRM_COPY = {
  cancel: { title: "确认取消订单？", body: "取消后商品会重新上架。", text: "取消订单", danger: true },
  confirm: { title: "确认已收到商品？", body: "确认后担保款将放给卖家，无法撤回。", text: "确认收货", danger: false },
  refund: { title: "确认退款？", body: "款项退回买家，商品将重新上架。", text: "退款", danger: true },
  regen: { title: "重新生成核销码？", body: "旧核销码会立即作废，错误次数清零。", text: "重新生成", danger: false },
} as const;

function Orders() {
  const { toast } = useSession();
  const { busy, run } = useAction();
  const [tab, setTab] = useState<"buy" | "sell">("buy");
  const [data, setData] = useState<OrdersResp | null>(null);
  const [pending, setPending] = useState<Pending>(null);
  const [codes, setCodes] = useState<Record<number, string>>({}); // 核销码明文只在内存里，刷新即消失
  const [inputs, setInputs] = useState<Record<number, string>>({});

  const load = useCallback(() => api.get<OrdersResp>(`/api/my/orders?tab=${tab}`).then(setData), [tab]);
  useEffect(() => { setData(null); load(); }, [load]);

  function issue(o: Order) {
    run(() => api.post<{ code: string }>(`/api/orders/${o.id}/verify-code`), "核销码已生成，请当面出示给卖家", (r) => { setCodes((c) => ({ ...c, [o.id]: r.code })); load(); });
  }

  async function pay(o: Order) {
    await run(() => api.post<{ succeeded: boolean; replayed: boolean; failureReason: string | null }>(`/api/orders/${o.id}/pay`), undefined, (r) => {
      if (r.succeeded) toast("ok", r.replayed ? "该订单已支付成功，未重复扣款" : "支付成功（模拟渠道，未产生真实扣款）");
      else toast("err", `支付失败：${r.failureReason}。订单仍为待付款，可以重试`);
      load();
    });
  }

  async function verify(o: Order) {
    await run(() => api.post<{ verified: boolean; remainingAttempts: number; locked: boolean }>(`/api/orders/${o.id}/verify`, { code: inputs[o.id] ?? "" }), undefined, (r) => {
      if (r.verified) toast("ok", "核销成功，交易完成，货款已放给你");
      else if (r.locked) toast("err", "核销码错误次数已达上限，已锁定。请让买家重新生成核销码，或由买家确认收货");
      else toast("err", `核销码错误，还可再试 ${r.remainingAttempts} 次`);
      setInputs((x) => ({ ...x, [o.id]: "" }));
      load();
    });
  }

  function doPending() {
    const p = pending!;
    setPending(null);
    if (p.kind === "regen") return issue(p.order);
    const done = { cancel: "订单已取消，商品已重新上架", confirm: "已确认收货，交易完成，货款已放给卖家", refund: "已退款，款项退回买家，商品已重新上架" }[p.kind];
    run(() => api.post(`/api/orders/${p.order.id}/${p.kind}`), done, load);
  }

  const buy = tab === "buy";
  return (
    <>
      <div role="tablist" aria-label="订单视角" className="mb-5 inline-flex rounded-xl bg-slate-100 p-1 text-sm">
        {(["buy", "sell"] as const).map((t) => (
          <button key={t} role="tab" aria-selected={tab === t} onClick={() => setTab(t)} className={`rounded-lg px-4 py-1.5 font-medium transition ${tab === t ? "bg-white text-slate-900 shadow-sm" : "text-slate-500"}`}>
            {t === "buy" ? "我买到的" : "我卖出的"}
          </button>
        ))}
      </div>
      <p className="mb-4 rounded-xl bg-indigo-50 px-4 py-2.5 text-xs text-indigo-800">
        付款为<b>模拟支付</b>，不产生真实扣款。待付款订单超过 {data?.paymentTimeoutMinutes ?? 30} 分钟未付款将自动取消。付款后货款先进入<b>担保账户</b>，当面交接并核销（或买家确认收货）后才放给卖家；无法如约面交时卖家可退款。
      </p>

      {!data && <Skeleton className="h-64" />}
      {data && data.orders.length === 0 && <Empty title="暂无订单" action={buy ? { href: "/", text: "去逛逛" } : undefined} />}
      <div className="space-y-4">
        {data?.orders.map((o) => {
          const src = img(o.itemCover);
          const paid = o.status.code === "PAID";
          return (
            <Card key={o.id} className="space-y-3">
              <div className="flex items-start gap-4">
                {/* eslint-disable-next-line @next/next/no-img-element */}
                {src ? <img src={src} alt="" className="h-16 w-20 shrink-0 rounded-lg object-cover" /> : <div className="h-16 w-20 shrink-0 rounded-lg bg-slate-100" />}
                <div className="min-w-0 flex-1">
                  <Link href={`/items/${o.itemId}`} className="block truncate font-medium text-slate-900 hover:text-indigo-600">{o.itemTitle}</Link>
                  <p className="mt-0.5 text-xs text-slate-500">订单号 {o.orderNo} · 下单 {when(o.createdAt)}</p>
                  <p className="mt-1 text-xs text-slate-600">
                    {buy ? "卖家" : "买家"}：{o.counterpart}{o.counterpartContact && <span className="text-slate-400"> · {o.counterpartContact}</span>}
                    <span className="mx-2 text-slate-300">|</span>面交点：{o.meetupPoint ?? "—"}
                  </p>
                </div>
                <div className="text-right">
                  <p className="text-lg font-semibold text-rose-600">{money(o.amount)}</p>
                  <div className="mt-1 flex flex-col items-end gap-1">
                    <StatusBadge kind="order" code={o.status.code} label={o.status.label} />
                    {o.cancelReason && <span className="text-xs text-slate-400">{o.cancelReason}</span>}
                    {o.verified && <span className="text-xs text-emerald-600">已面交核销</span>}
                  </div>
                </div>
              </div>

              <OrderAppointment orderId={o.id} paid={paid} />
              {codes[o.id] && paid && (
                <div className="flex flex-col gap-2 rounded-xl bg-emerald-50 px-4 py-3 ring-1 ring-emerald-200 sm:flex-row sm:items-center sm:justify-between">
                  <div className="min-w-0">
                    <p className="text-xs text-emerald-800">面交核销码（只显示这一次，请当面出示给卖家）</p>
                    <p className="font-mono text-2xl font-bold tracking-[0.25em] text-emerald-700 sm:text-3xl sm:tracking-[0.3em]">{codes[o.id]}</p>
                  </div>
                  <Button size="sm" variant="secondary" onClick={() => setCodes((c) => { const n = { ...c }; delete n[o.id]; return n; })}>隐藏</Button>
                </div>
              )}

              <div className="flex flex-wrap items-center justify-end gap-2">
                <Link href={`/users/${o.counterpartUserId}`} className="rounded-lg px-3 py-2 text-sm text-indigo-700">对方信用与公开评价</Link>
                {o.status.code === "COMPLETED" && <Link href={`/orders/${o.id}/review`} className="rounded-lg px-3 py-2 text-sm text-indigo-700 ring-1 ring-indigo-200">交易评价与对方信用</Link>}
                {buy && o.status.code === "PENDING_PAYMENT" && (
                  <>
                    <Button size="sm" disabled={busy} onClick={() => pay(o)}>模拟支付</Button>
                    <Button size="sm" variant="secondary" disabled={busy} onClick={() => setPending({ kind: "cancel", order: o })}>取消订单</Button>
                  </>
                )}
                {buy && paid && (
                  <>
                    <Button size="sm" variant="secondary" disabled={busy} onClick={() => (o.hasVerifyCode ? setPending({ kind: "regen", order: o }) : issue(o))}>{o.hasVerifyCode ? "重新生成核销码" : "生成核销码"}</Button>
                    <Button size="sm" variant="success" disabled={busy} onClick={() => setPending({ kind: "confirm", order: o })}>确认收货</Button>
                  </>
                )}
                {!buy && paid && (
                  <>
                    {o.hasVerifyCode ? (
                      <form className="flex items-center gap-2" onSubmit={(e) => { e.preventDefault(); verify(o); }}>
                        <input className={`${inputCls} !w-36 font-mono tracking-widest`} inputMode="numeric" maxLength={6} pattern="\d{6}" required placeholder="6 位核销码"
                          value={inputs[o.id] ?? ""} onChange={(e) => setInputs((x) => ({ ...x, [o.id]: e.target.value.replace(/\D/g, "") }))} />
                        <Button size="sm" variant="success" type="submit" disabled={busy}>核销</Button>
                        {o.verifyFailures > 0 && <span className="text-xs text-amber-600">已错误 {o.verifyFailures} 次</span>}
                      </form>
                    ) : <span className="text-xs text-slate-500">等待买家生成核销码</span>}
                    <Button size="sm" variant="danger" disabled={busy} onClick={() => setPending({ kind: "refund", order: o })}>退款</Button>
                  </>
                )}
              </div>
            </Card>
          );
        })}
      </div>

      <Confirm open={!!pending} title={pending ? CONFIRM_COPY[pending.kind].title : ""} body={pending ? CONFIRM_COPY[pending.kind].body : ""}
        confirmText={pending ? CONFIRM_COPY[pending.kind].text : ""} danger={pending ? CONFIRM_COPY[pending.kind].danger : false}
        onCancel={() => setPending(null)} onConfirm={doPending} />
    </>
  );
}

export default function OrdersPage() {
  return (
    <RequireLogin>
      <h1 className="mb-6 text-2xl font-bold text-slate-900">我的订单</h1>
      <Orders />
    </RequireLogin>
  );
}
