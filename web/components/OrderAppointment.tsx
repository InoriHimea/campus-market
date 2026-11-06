"use client";

import { useEffect, useState } from "react";
import { api, ApiError, when, type Appointment, type Meetup } from "@/lib/api";
import { useSession } from "@/components/session";
import { Badge, Button, inputCls } from "@/components/ui";

const labels = { PROPOSED: "待对方确认", CONFIRMED: "已确认", CANCELLED: "已取消" };

export function OrderAppointment({ orderId, paid }: { orderId: number; paid: boolean }) {
  const { me } = useSession();
  const [appointment, setAppointment] = useState<Appointment | null>(null);
  const [loaded, setLoaded] = useState(false);
  const [points, setPoints] = useState<Meetup[]>([]);
  const [point, setPoint] = useState("");
  const [time, setTime] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [refresh, setRefresh] = useState(0);
  useEffect(() => {
    let active = true;
    let timer: number;
    async function poll() {
      try {
        const result = await api.get<Appointment | null>(`/api/orders/${orderId}/appointment`);
        if (active) { setAppointment(result); setLoaded(true); setError(""); }
      } catch (e) { if (active) setError(e instanceof ApiError ? e.message : "无法加载面交预约"); }
      finally { if (active && paid) timer = window.setTimeout(poll, 5000); }
    }
    poll();
    api.get<Meetup[]>("/api/meetup-points").then((rows) => { if (active) setPoints(rows.filter((p) => p.enabled)); }).catch(() => {});
    return () => { active = false; window.clearTimeout(timer); };
  }, [orderId, paid, refresh]);

  async function act(action: "propose" | "confirm" | "cancel") {
    if (busy) return;
    setBusy(true); setError("");
    try {
      if (action === "propose" && (!point || !time || new Date(time).getTime() <= Date.now())) throw new Error("请选择未来时间与有效面交点");
      const result = await api.post<Appointment>(`/api/orders/${orderId}/appointment${action === "propose" ? "" : `/${action}`}`, action === "propose" ? { pointId: Number(point), scheduledAt: time.length === 16 ? `${time}:00` : time } : undefined);
      setAppointment(result); setLoaded(true);
    } catch (e) { setError(e instanceof Error ? e.message : "操作失败，请重试"); }
    finally { setBusy(false); }
  }

  return <section aria-label="面交预约" data-appointment-order={orderId} className="space-y-3 rounded-xl bg-slate-50 p-3">
    <div className="flex flex-wrap items-center gap-2"><h3 className="text-sm font-semibold">面交预约</h3>{appointment && <Badge tone={appointment.status === "CONFIRMED" ? "emerald" : appointment.status === "PROPOSED" ? "amber" : "slate"}>{labels[appointment.status]}</Badge>}</div>
    {error && <div role="alert" className="text-sm text-rose-700">{error}<Button size="sm" variant="ghost" onClick={() => setRefresh((v) => v + 1)}>重新加载</Button></div>}
    {appointment && <p className="break-words text-sm text-slate-600">{appointment.pointName} · {when(appointment.scheduledAt)} · {appointment.proposerId === me?.id ? "我发起" : "对方发起"}</p>}
    {loaded && !appointment && <p className="text-xs text-slate-500">尚未预约{paid ? "，双方任一人可发起，对方确认后生效。" : "，付款后可发起预约。"}</p>}
    {paid && appointment?.status === "PROPOSED" && <div className="flex flex-wrap items-center gap-2">
      {appointment.proposerId !== me?.id ? <Button size="sm" disabled={busy} onClick={() => act("confirm")}>确认面交预约</Button> : <p className="text-xs text-amber-800">等待对方确认，不可自行确认。</p>}
      <Button size="sm" variant="secondary" disabled={busy} onClick={() => act("cancel")}>取消面交预约</Button>
    </div>}
    {paid && appointment?.status === "CONFIRMED" && <Button size="sm" variant="secondary" disabled={busy} onClick={() => act("cancel")}>取消面交预约</Button>}
    {paid && loaded && (!appointment || appointment.status === "CANCELLED") && <form className="grid min-w-0 gap-3 sm:grid-cols-2" onSubmit={(e) => { e.preventDefault(); act("propose"); }}>
      <label className="min-w-0 text-sm">预约面交点<select aria-label="预约面交点" required className={`${inputCls} mt-1`} value={point} onChange={(e) => setPoint(e.target.value)}><option value="">请选择…</option>{points.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}</select></label>
      <label className="min-w-0 text-sm">预约时间<input aria-label="预约时间" type="datetime-local" required className={`${inputCls} mt-1 min-w-0 max-w-full`} value={time} onChange={(e) => setTime(e.target.value)} /></label>
      <Button className="sm:col-span-2 sm:justify-self-start" type="submit" disabled={busy}>发起面交预约</Button>
    </form>}
  </section>;
}
