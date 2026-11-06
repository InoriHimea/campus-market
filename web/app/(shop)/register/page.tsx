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
    <div className="mx-auto grid max-w-4xl overflow-hidden rounded-xl border border-slate-200 bg-white md:grid-cols-[0.9fr_1.1fr]">
      <aside className="hidden flex-col justify-between border-r border-slate-200 bg-[var(--brand-soft)] p-10 md:flex">
        <Logo />
        <div className="py-12"><p className="mb-4 text-xs font-medium tracking-widest text-[var(--brand)]">校园生活 · 闲置流转</p><h2 className="text-3xl font-semibold leading-relaxed text-slate-900">从一件闲置，连接校园生活</h2><p className="mt-5 text-sm leading-7 text-slate-600">教材、数码与生活好物，在熟悉的校园里继续发挥价值。</p></div>
        <p className="border-t border-emerald-900/10 pt-5 text-xs leading-6 text-slate-600">选择校内面交点，当面核对商品。<br />确认交接后，再完成核销。</p>
      </aside>
      <div className="p-5 sm:p-8 lg:p-10">
      <div className="mb-6 text-slate-900 md:hidden"><Logo /></div>
      <h1 className="text-2xl font-semibold text-slate-900">加入校园集市</h1>
      <p className="mb-7 mt-2 text-sm text-slate-500">创建账号，开始你的校园闲置交易。</p>
      <Card className="!rounded-none !border-0 !bg-transparent !p-0 !shadow-none !ring-0">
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
      <p className="mt-4 text-center text-sm text-slate-500">已有账号？<Link href="/login" className="font-medium text-[var(--brand)]">登录</Link></p>
      </div>
    </div>
  );
}
