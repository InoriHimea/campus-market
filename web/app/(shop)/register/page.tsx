"use client";

import Link from "next/link";
import { useState } from "react";
import { useRouter } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useSession } from "@/components/session";
import { Button, Card, Field, inputCls } from "@/components/ui";
import { Logo } from "@/components/Logo";

export default function RegisterPage() {
  const router = useRouter();
  const { toast } = useSession();
  const [errs, setErrs] = useState<Record<string, string>>({});
  const [msg, setMsg] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const password = String(f.get("password") ?? "");
    if (password !== String(f.get("confirm") ?? "")) {
      setErrs({ confirm: "两次输入的密码不一致" });
      return;
    }
    setBusy(true);
    setErrs({});
    setMsg(null);
    try {
      await api.post("/api/auth/register", {
        username: String(f.get("username") ?? "").trim(), password,
        nickname: String(f.get("nickname") ?? "").trim(), contact: String(f.get("contact") ?? "").trim() || null,
      });
      toast("ok", "注册成功，请登录");
      router.push("/login");
    } catch (err) {
      if (err instanceof ApiError) { setErrs(err.fields ?? {}); setMsg(err.fields ? null : err.message); }
      else setMsg("无法连接服务器");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="mx-auto max-w-sm pt-2 sm:pt-6">
      <div className="mb-6 flex justify-center text-slate-900"><Logo /></div>
      <h1 className="mb-6 text-center text-2xl font-bold text-slate-900">注册</h1>
      <Card>
        <form className="space-y-4" onSubmit={submit}>
          <Field label="用户名" error={errs.username} hint="3-20 位字母、数字或下划线"><input name="username" required className={inputCls} autoComplete="username" /></Field>
          <Field label="昵称" error={errs.nickname}><input name="nickname" required maxLength={20} className={inputCls} /></Field>
          <Field label="密码" error={errs.password} hint="8-50 位"><input name="password" type="password" required minLength={8} className={inputCls} autoComplete="new-password" /></Field>
          <Field label="确认密码" error={errs.confirm}><input name="confirm" type="password" required className={inputCls} autoComplete="new-password" /></Field>
          <Field label="联系方式（选填）" error={errs.contact} hint="交易双方在订单页可见，如微信号"><input name="contact" maxLength={50} className={inputCls} /></Field>
          {msg && <p role="alert" className="rounded-lg bg-rose-50 p-2.5 text-sm text-rose-700">{msg}</p>}
          <Button type="submit" className="w-full" disabled={busy}>{busy ? "提交中…" : "注册"}</Button>
        </form>
      </Card>
      <p className="mt-4 text-center text-sm text-slate-500">已有账号？<Link href="/login" className="font-medium text-indigo-600">登录</Link></p>
    </div>
  );
}
