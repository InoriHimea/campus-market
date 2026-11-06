"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { api, ApiError, when, type SellerApplicationRow } from "@/lib/api";
import { RequireLogin } from "@/components/RequireLogin";
import { useSession } from "@/components/session";
import { Badge, Button, Card, Empty, Field, Skeleton, inputCls } from "@/components/ui";

type Tone = "amber" | "emerald" | "rose" | "slate";
const STATUS_TONE: Record<string, Tone> = { PENDING: "amber", APPROVED: "emerald", REJECTED: "rose", WITHDRAWN: "slate" };

function Apply() {
  const { me, refresh, toast } = useSession();
  const [rows, setRows] = useState<SellerApplicationRow[] | null>(null);
  const [form, setForm] = useState({ realName: "", studentNo: "", meetPlaces: "", contact: "", promise: false });
  const [err, setErr] = useState("");
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => api.get<SellerApplicationRow[]>("/api/seller/applications/mine").then(setRows), []);
  useEffect(() => { load(); }, [load]);
  // 被驳回时把原资料回填进表单，符合需求文档 8.11「驳回可修改后重新提交」
  useEffect(() => {
    const last = rows?.[0];
    if (last && last.status === "REJECTED") {
      setForm((f) => ({ ...f, realName: last.realName, studentNo: last.studentNo ?? "", meetPlaces: last.meetPlaces, contact: last.contact ?? "" }));
    }
  }, [rows]);

  async function submit() {
    setErr(""); setBusy(true);
    try {
      await api.post<SellerApplicationRow>("/api/seller/applications", form);
      await refresh();
      await load();
      toast("ok", "申请已提交，等待管理员审核");
    } catch (e) {
      setErr(e instanceof ApiError ? e.message : "提交失败");
    } finally { setBusy(false); }
  }

  async function withdraw(id: number) {
    setBusy(true);
    try {
      await api.post(`/api/seller/applications/${id}/withdraw`);
      await refresh();
      await load();
      toast("info", "申请已撤回");
    } finally { setBusy(false); }
  }

  if (!me || !rows) return <Skeleton className="h-64" />;

  if (!me.campusVerified) {
    return <Empty title="还没有通过校园认证" hint="卖家的身份需要先认证，才能保证交易双方都是本校学生。" action={{ href: "/verify", text: "去认证" }} />;
  }

  const pending = rows.find((r) => r.status === "PENDING");
  const approved = me.sellerStatus === "APPROVED";

  return (
    <div className="space-y-4">
      {approved && (
        <Card>
          <div className="flex flex-wrap items-center gap-2">
            <Badge tone="emerald">卖家资格已通过</Badge>
            <Link href="/sell" className="text-sm font-medium text-indigo-600 hover:text-indigo-500">去发布第一件商品 →</Link>
          </div>
        </Card>
      )}

      {pending && (
        <Card className="space-y-2">
          <div className="flex items-center gap-2">
            <Badge tone="amber">审核中</Badge>
            <span className="text-sm text-slate-500">提交于 {when(pending.createdAt)}</span>
          </div>
          <p className="text-sm text-slate-600">资料已提交，通常在一个工作日内处理。审核期间不能重复提交。</p>
          <Button variant="secondary" size="sm" disabled={busy} onClick={() => withdraw(pending.id)}>撤回申请</Button>
        </Card>
      )}

      {!approved && !pending && (
        <Card className="space-y-4">
          {me.sellerStatus === "REJECTED" && me.sellerRejectReason && (
            <p className="rounded-lg bg-rose-50 p-3 text-sm text-rose-700 ring-1 ring-rose-200">
              上次申请被驳回：{me.sellerRejectReason}。修改资料后可重新提交。
            </p>
          )}
          {me.sellerStatus === "SUSPENDED" && me.sellerRejectReason && (
            <p className="rounded-lg bg-rose-50 p-3 text-sm text-rose-700 ring-1 ring-rose-200">
              卖家资格已被取消：{me.sellerRejectReason}。如有疑问请联系管理员申诉。
            </p>
          )}
          <Field label="真实姓名" hint="只在后台对管理员可见，不会展示在商品页。" error={err || undefined}>
            <input className={inputCls} value={form.realName} onChange={(e) => setForm({ ...form, realName: e.target.value })} maxLength={30} />
          </Field>
          <Field label="学号" hint="选填，用于与校园认证信息核对。">
            <input className={inputCls} value={form.studentNo} onChange={(e) => setForm({ ...form, studentNo: e.target.value })} maxLength={20} />
          </Field>
          <Field label="常用面交地点" hint="例如「图书馆门口、食堂门口」，方便买家约时间。">
            <input className={inputCls} value={form.meetPlaces} onChange={(e) => setForm({ ...form, meetPlaces: e.target.value })} maxLength={200} />
          </Field>
          <Field label="联系方式（选填）">
            <input className={inputCls} value={form.contact} onChange={(e) => setForm({ ...form, contact: e.target.value })} maxLength={50} />
          </Field>
          <label className="flex items-start gap-2 text-sm text-slate-700">
            <input type="checkbox" className="mt-1" checked={form.promise} onChange={(e) => setForm({ ...form, promise: e.target.checked })} />
            <span>我承诺不发布违禁品与来源不明的物品，交易在校内公共场所当面进行。</span>
          </label>
          <p className="text-xs text-slate-500">学生证照片上传未实现：当前版本只采集姓名、学号与承诺，照片核验需要文件存储与人工流程（见需求文档 3.4）。</p>
          <Button disabled={busy} onClick={submit}>提交申请</Button>
        </Card>
      )}

      {rows.length > 0 && (
        <Card>
          <h2 className="mb-3 text-sm font-semibold text-slate-700">申请记录</h2>
          <ul className="space-y-2">
            {rows.map((r) => (
              <li key={r.id} className="flex flex-wrap items-center gap-2 border-b border-slate-100 pb-2 text-sm last:border-0 last:pb-0">
                <Badge tone={STATUS_TONE[r.status] ?? "slate"}>{r.statusLabel}</Badge>
                <span className="text-slate-500">{when(r.createdAt)}</span>
                <span className="text-slate-600">{r.realName}</span>
                {r.rejectReason && <span className="text-rose-600">理由：{r.rejectReason}</span>}
              </li>
            ))}
          </ul>
        </Card>
      )}
    </div>
  );
}

export default function SellerApplyPage() {
  return (
    <RequireLogin>
      <div className="mx-auto max-w-xl">
        <h1 className="mb-1 text-2xl font-bold text-slate-900">成为卖家</h1>
        <p className="mb-6 text-sm text-slate-500">校园认证 → 提交申请 → 管理员审核。通过后即可发布商品。</p>
        <Apply />
      </div>
    </RequireLogin>
  );
}
