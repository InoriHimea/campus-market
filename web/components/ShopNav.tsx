"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { useSession } from "@/components/session";
import { Button } from "@/components/ui";
import { Logo } from "@/components/Logo";
import { WidthToggle, containerCls, useWidth } from "@/components/layout-pref";

const links = [
  { href: "/", text: "逛一逛" },
  { href: "/sell", text: "发布闲置", auth: true },
  { href: "/my/items", text: "我的发布", auth: true },
  { href: "/my/orders", text: "我的订单", auth: true },
  { href: "/my/favorites", text: "收藏", auth: true },
];

export function ShopNav() {
  const { me, ready, signOut, toast } = useSession();
  const { width } = useWidth();
  const path = usePathname();
  const router = useRouter();
  const [open, setOpen] = useState(false);

  // 路由变化后收起移动端菜单，否则点链接跳转后菜单仍然盖在页面上
  useEffect(() => setOpen(false), [path]);

  async function out() {
    await signOut();
    toast("info", "已退出登录");
    router.push("/");
  }

  // 会话未就绪（ready=false）时还不知道是谁：此时只渲染公开入口，
  // 否则已登录用户会先看到“登录/注册”、菜单项随后跳变，视觉与可达性都不对。
  const visible = ready ? links.filter((l) => !l.auth || me) : links.filter((l) => !l.auth);

  return (
    <header className="sticky top-0 z-30 border-b border-slate-200/70 bg-white/85 backdrop-blur">
      <div className={`${containerCls(width)} flex h-14 items-center gap-3 sm:gap-6`}>
        <Link href="/" className="shrink-0 text-slate-900">
          <Logo />
        </Link>
        <nav className="hidden gap-1 md:flex">
          {visible.map((l) => (
            <Link key={l.href} href={l.href}
              className={`rounded-lg px-3 py-1.5 text-sm transition ${path === l.href ? "bg-indigo-50 font-medium text-indigo-700" : "text-slate-600 hover:bg-slate-100"}`}>
              {l.text}
            </Link>
          ))}
          {me?.role === "ADMIN" && (
            <Link href="/admin" className="rounded-lg px-3 py-1.5 text-sm text-violet-700 hover:bg-violet-50">管理后台</Link>
          )}
        </nav>
        <div className="ml-auto flex items-center gap-2">
          <WidthToggle className="hidden sm:flex" />
          {ready && me && (
            <>
              <span className="hidden text-sm text-slate-500 lg:inline">你好，{me.nickname}</span>
              <Button variant="secondary" size="sm" onClick={out}>退出</Button>
            </>
          )}
          {ready && !me && (
            <>
              <Link href="/login" className="rounded-lg px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-100">登录</Link>
              <Link href="/register" className="rounded-lg bg-indigo-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-indigo-500">注册</Link>
            </>
          )}
          <button className="rounded-lg p-2 text-slate-600 hover:bg-slate-100 md:hidden" aria-label="菜单" aria-expanded={open} onClick={() => setOpen(!open)}>
            <svg viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="1.8">
              {open
                ? <path d="M6 6l12 12M18 6L6 18" strokeLinecap="round" />
                : <path d="M4 7h16M4 12h16M4 17h16" strokeLinecap="round" />}
            </svg>
          </button>
        </div>
      </div>
      {open && (
        <nav className="border-t border-slate-200/70 bg-white px-4 py-2.5 md:hidden">
          <div className="flex flex-col gap-0.5">
            {!ready && <span className="px-3 py-2.5 text-sm text-slate-400">加载中…</span>}
            {visible.map((l) => (
              <Link key={l.href} href={l.href}
                className={`rounded-lg px-3 py-2.5 text-sm ${path === l.href ? "bg-indigo-50 font-medium text-indigo-700" : "text-slate-700 hover:bg-slate-100"}`}>
                {l.text}
              </Link>
            ))}
            {me?.role === "ADMIN" && (
              <Link href="/admin" className="rounded-lg px-3 py-2.5 text-sm font-medium text-violet-700 hover:bg-violet-50">管理后台</Link>
            )}
          </div>
          <div className="mt-2 flex items-center justify-between border-t border-slate-100 pt-2.5">
            <span className="text-xs text-slate-400">内容宽度</span>
            <WidthToggle />
          </div>
        </nav>
      )}
    </header>
  );
}
