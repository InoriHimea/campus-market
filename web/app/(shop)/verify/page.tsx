"use client";

import Link from "next/link";
import { useState } from "react";
import { api, ApiError, type CodeSent, type Me } from "@/lib/api";
import { RequireLogin } from "@/components/RequireLogin";
import { useSession } from "@/components/session";
import { Badge, Button, Card, Field, inputCls } from "@/components/ui";

const KINDS = [
  { code: "EMAIL", label: "校园邮箱", placeholder: "例如 you@campus.edu.cn", hint: "只接受学校邮箱域名；域名清单是示例值，不是某所学校的真实清单。" },
  { code: "STUDENT_NO", label: "学号", placeholder: "8–12 位数字", hint: "按 8–12 位纯数字的示例规则判定。" },
] as const;

function Form() {
  const { me, refresh, toast } = useSession();
  const [kind, setKind] = useState<"EMAIL" | "STUDENT_NO">("EMAIL");
  const [value, setValue] = useState("");
  const [code, setCode] = useState("");
  const [sent, setSent] = useState<CodeSent | null>(null);
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState("");
  const current = KINDS.find((k) => k.code === kind)!;

  async function send() {
    setErr(""); setBusy(true);
    try {
      setSent(await api.post<CodeSent>("/api/auth/campus/code", { kind, value }));
      toast("info", "验证码已下发（模拟：不会真的发邮件/短信）");
    } catch (e) {
      setErr(e instanceof ApiError ? e.message : "下发失败");
    } finally { setBusy(false); }
  }

  async function confirm() {
    setErr(""); setBusy(true);
    try {
      const m = await api.post<Me>("/api/auth/campus/confirm", { kind, value, code });
      await refresh();
      toast("ok", `校园认证完成：${m.campusCredential ?? ""}`);
    } catch (e) {
      setErr(e instanceof ApiError ? e.message : "认证失败");
    } finally { setBusy(false); }
  }

  if (me?.campusVerified) {
    return (
      <Card className="space-y-3">
        <div className="flex items-center gap-2">
          <Badge tone="emerald">已认证</Badge>
          <span className="font-mono text-sm text-slate-600">{me.campusCredential}</span>
        </div>
        <p className="text-sm text-slate-600">
          校园认证已完成。{me.sellerStatus === "APPROVED" ? "你已经是认证卖家，可以发布商品。" : "下一步是申请卖家资格。"}
        </p>
        {me.sellerStatus !== "APPROVED" && (
          <Link href="/seller/apply" className="inline-block text-sm font-medium text-indigo-600 hover:text-indigo-500">去申请卖家资格 →</Link>
        )}
      </Card>
    );
  }

  return (
    <Card className="space-y-4">
      <div className="flex gap-2">
        {KINDS.map((k) => (
          <button key={k.code} type="button" onClick={() => { setKind(k.code); setSent(null); setValue(""); setCode(""); }}
            className={`rounded-lg px-3 py-1.5 text-sm ring-1 ${kind === k.code ? "bg-indigo-50 font-medium text-indigo-700 ring-indigo-200" : "text-slate-600 ring-slate-200 hover:bg-slate-50"}`}>
            {k.label}
          </button>
        ))}
      </div>

      <Field label={current.label} hint={current.hint} error={err || undefined}>
        <input className={inputCls} value={value} onChange={(e) => setValue(e.target.value)} placeholder={current.placeholder} autoComplete="off" />
      </Field>

      <div className="flex flex-wrap items-center gap-2">
        <Button disabled={busy || !value.trim()} onClick={send}>发送验证码</Button>
        {sent && <span className="text-xs text-slate-500">{sent.validSeconds} 秒内有效，只能用一次</span>}
      </div>

      {sent && (
        <div className="rounded-xl bg-amber-50 p-3 text-xs leading-relaxed text-amber-900 ring-1 ring-amber-200">
          <p className="font-medium">当前是本地模拟实现，没有发送任何邮件或短信。</p>
          <p className="mt-1">{sent.note}</p>
          <p className="mt-1">本次验证码：<span className="font-mono text-sm font-semibold">{sent.debugCode}</span>（真实接入后这个字段必须去掉）</p>
        </div>
      )}

      <Field label="验证码">
        <input className={inputCls} value={code} onChange={(e) => setCode(e.target.value.replace(/\D/g, "").slice(0, 6))}
          placeholder="6 位数字" inputMode="numeric" autoComplete="one-time-code" />
      </Field>
      <Button disabled={busy || code.length !== 6} onClick={confirm}>完成认证</Button>
    </Card>
  );
}

export default function VerifyPage() {
  return (
    <RequireLogin>
      <div className="mx-auto max-w-xl">
        <h1 className="mb-1 text-2xl font-bold text-slate-900">校园认证</h1>
        <p className="mb-6 text-sm text-slate-500">认证是发布商品与申请卖家资格的前置条件。一个邮箱或学号只能认证一个账号。</p>
        <Form />
      </div>
    </RequireLogin>
  );
}
