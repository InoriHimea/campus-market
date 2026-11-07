"use client";

import Link from "next/link";
import { Suspense, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { ApiError, login } from "@/lib/api";
import { useSession } from "@/components/session";
import { Button, Card, Field, inputCls } from "@/components/ui";
import { Logo } from "@/components/Logo";

/**
 * 只接受站内路径，避免被构造成开放重定向。不能只看字符串前缀：浏览器把 "\" 当作 "/"，
 * "/\evil.com" 会被解析成 //evil.com。按浏览器的规则解析后比较源，再只取路径部分。
 */
function safeNext(next: string | null): string | null {
  if (!next) return null;
  try {
    const url = new URL(next, window.location.origin);
    return url.origin === window.location.origin ? url.pathname + url.search + url.hash : null;
  } catch {
    return null; // 无法解析的地址一律回到默认页
  }
}

function LoginForm() {
  const router = useRouter();
  const next = useSearchParams().get("next");
  const { refresh, toast } = useSession();
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    const f = new FormData(e.currentTarget);
    try {
      await login(String(f.get("username") ?? ""), String(f.get("password") ?? ""));
      const me = await refresh();
      toast("ok", `欢迎回来，${me?.nickname ?? ""}`);
      router.push(safeNext(next) ?? (me?.role === "ADMIN" ? "/admin" : "/"));
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "无法连接服务器");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="mx-auto grid max-w-4xl overflow-hidden rounded-xl border border-slate-200 bg-white md:grid-cols-[0.9fr_1.1fr]">
      <aside className="hidden flex-col justify-between border-r border-slate-200 bg-[var(--brand-soft)] p-10 md:flex">
        <Logo />
        <div className="py-12"><p className="mb-4 text-xs font-medium tracking-widest text-[var(--brand)]">校园生活 · 闲置流转</p><h2 className="text-3xl font-semibold leading-relaxed text-slate-900">让闲置找到下一位主人</h2><p className="mt-5 text-sm leading-7 text-slate-600">教材、数码与生活好物，在熟悉的校园里继续发挥价值。</p></div>
        <p className="border-t border-emerald-900/10 pt-5 text-xs leading-6 text-slate-600">选择校内面交点，当面核对商品。<br />确认交接后，再完成核销。</p>
      </aside>
      <div className="p-5 sm:p-8 lg:p-10">
      <div className="mb-6 text-slate-900 md:hidden"><Logo /></div>
      <h1 className="text-2xl font-semibold text-slate-900">欢迎回到校园集市</h1>
      <p className="mb-7 mt-2 text-sm text-slate-500">登录后，继续收藏、交流和交易。</p>
      <Card className="!rounded-none !border-0 !bg-transparent !p-0 !shadow-none !ring-0">
        <form className="space-y-4" onSubmit={submit}>
          <Field label="用户名"><input name="username" required autoComplete="username" className={inputCls} /></Field>
          <Field label="密码"><input name="password" type="password" required autoComplete="current-password" className={inputCls} /></Field>
          {error && <p role="alert" className="rounded-lg bg-rose-50 p-2.5 text-sm text-rose-700">{error}</p>}
          <Button type="submit" className="w-full" disabled={busy}>{busy ? "登录中…" : "登录"}</Button>
        </form>
      </Card>
      <p className="mt-4 text-center text-sm text-slate-500">还没有账号？<Link href="/register" className="font-medium text-[var(--brand)]">注册</Link></p>
      </div>
    </div>
  );
}

export default function LoginPage() {
  return <Suspense><LoginForm /></Suspense>;
}
