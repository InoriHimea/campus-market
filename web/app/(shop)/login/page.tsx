"use client";

import Link from "next/link";
import { Suspense, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { ApiError, login } from "@/lib/api";
import { useSession } from "@/components/session";
import { Button, Card, Field, inputCls } from "@/components/ui";
import { Logo } from "@/components/Logo";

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
      // 只接受站内路径，避免被构造成开放重定向。
      const safe = next && next.startsWith("/") && !next.startsWith("//") ? next : me?.role === "ADMIN" ? "/admin" : "/";
      router.push(safe);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "无法连接服务器");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="mx-auto max-w-sm pt-6 sm:pt-10">
      <div className="mb-6 flex justify-center text-slate-900"><Logo /></div>
      <h1 className="mb-6 text-center text-2xl font-bold text-slate-900">登录</h1>
      <Card>
        <form className="space-y-4" onSubmit={submit}>
          <Field label="用户名"><input name="username" required autoComplete="username" className={inputCls} /></Field>
          <Field label="密码"><input name="password" type="password" required autoComplete="current-password" className={inputCls} /></Field>
          {error && <p role="alert" className="rounded-lg bg-rose-50 p-2.5 text-sm text-rose-700">{error}</p>}
          <Button type="submit" className="w-full" disabled={busy}>{busy ? "登录中…" : "登录"}</Button>
        </form>
      </Card>
      <p className="mt-4 text-center text-sm text-slate-500">还没有账号？<Link href="/register" className="font-medium text-indigo-600">注册</Link></p>
    </div>
  );
}

export default function LoginPage() {
  return <Suspense><LoginForm /></Suspense>;
}
