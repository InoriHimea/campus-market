"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { useSession } from "@/components/session";
import { Button } from "@/components/ui";
import { Logo } from "@/components/Logo";
import { WidthToggle, containerCls, useWidth } from "@/components/layout-pref";
import { api } from "@/lib/api";

const links = [
  { href: "/", text: "逛一逛" },
  { href: "/sell", text: "发布闲置", auth: true },
  { href: "/my/items", text: "我的发布", auth: true },
  { href: "/my/orders", text: "我的订单", auth: true },
  { href: "/my/offers", text: "议价", auth: true },
  { href: "/messages", text: "私信", auth: true },
  { href: "/my/favorites", text: "收藏", auth: true },
  { href: "/notifications", text: "通知", auth: true },
  { href: "/my/reports", text: "举报申诉", auth: true },
];

export function ShopNav() {
  const { me, ready, signOut, toast } = useSession();
  const { width } = useWidth();
  const path = usePathname();
  const router = useRouter();
  const [open, setOpen] = useState(false);
  const [unread, setUnread] = useState(0);
  useEffect(() => {
    if (!me) { setUnread(0); return; }
    let active = true;
    let timer: number;
    async function poll() {
      try { const count = await api.get<number>("/api/conversations/unread-count"); if (active) setUnread(count); }
      catch { /* Keep the last known badge while offline. */ }
      finally { if (active) timer = window.setTimeout(poll, 5000); }
    }
    poll();
    return () => { active = false; window.clearTimeout(timer); };
  }, [me?.id, path]);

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
    <header className="sticky top-0 z-30 border-b border-slate-200/70 bg-white">
      <div className={`${containerCls(width)} flex min-h-16 items-center gap-3 py-2 sm:gap-5`}>
        <Link href="/" className="shrink-0 text-slate-900">
          <Logo />
        </Link>
        <nav className="hidden gap-0.5 2xl:flex">
          {visible.map((l) => (
            <Link key={l.href} href={l.href}
              className={`rounded-lg px-2.5 py-2 text-sm transition-colors ${path === l.href ? "bg-[var(--brand-soft)] font-semibold text-[var(--brand)]" : "text-slate-600 hover:bg-slate-100"}`}>
              {l.text}{l.href === "/messages" && unread > 0 && <span className="ml-1 rounded-full bg-rose-600 px-1.5 text-xs text-white" aria-label={`${unread} 条未读私信`}>{unread}</span>}
            </Link>
          ))}
          {me?.role === "ADMIN" && (
            <Link href="/admin" className="rounded-lg px-3 py-1.5 text-sm text-[var(--brand)] hover:bg-[var(--brand-soft)]">管理后台</Link>
          )}
        </nav>
        <div className="ml-auto flex items-center gap-2">
          <WidthToggle className="hidden sm:flex" />
          {ready && me && (
            <>
              <Link href={`/users/${me.id}`} className="text-xs text-indigo-700">我的信用</Link>
              <Link href="/verify" className="hidden text-sm text-slate-500 hover:text-slate-700 lg:inline" title="校园认证与卖家资格状态">
                {me.campusVerified
                  ? <span className="text-emerald-700">已认证{me.sellerStatus === "APPROVED" ? "卖家" : ""}</span>
                  : <span className="text-amber-700">未认证</span>}
              </Link>
              <Button variant="secondary" size="sm" onClick={out}>退出</Button>
            </>
          )}
          {ready && !me && (
            <>
              <Link href="/login" className="rounded-lg px-3 py-1.5 text-sm text-slate-600 hover:bg-slate-100">登录</Link>
              <Link href="/register" className="rounded-lg bg-[var(--brand)] px-4 py-2 text-sm font-medium text-white hover:bg-[var(--brand-strong)]">注册</Link>
            </>
          )}
          <button className="rounded-lg p-2 text-slate-600 hover:bg-slate-100 2xl:hidden" aria-label="菜单" aria-expanded={open} onClick={() => setOpen(!open)}>
            <svg viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="1.8">
              {open
                ? <path d="M6 6l12 12M18 6L6 18" strokeLinecap="round" />
                : <path d="M4 7h16M4 12h16M4 17h16" strokeLinecap="round" />}
            </svg>
          </button>
        </div>
      </div>
      {open && (
        <nav className="border-t border-slate-200/70 bg-white px-4 py-2.5 2xl:hidden">
          <div className="flex flex-col gap-0.5">
            {!ready && <span className="px-3 py-2.5 text-sm text-slate-400">加载中…</span>}
            {visible.map((l) => (
              <Link key={l.href} href={l.href}
                className={`rounded-lg px-3 py-2.5 text-sm ${path === l.href ? "bg-[var(--brand-soft)] font-semibold text-[var(--brand)]" : "text-slate-700 hover:bg-slate-100"}`}>
                {l.text}{l.href === "/messages" && unread > 0 && <span className="ml-1 rounded-full bg-rose-600 px-1.5 text-xs text-white" aria-label={`${unread} 条未读私信`}>{unread}</span>}
              </Link>
            ))}
            {me?.role === "ADMIN" && (
              <Link href="/admin" className="rounded-lg px-3 py-2.5 text-sm font-medium text-[var(--brand)] hover:bg-[var(--brand-soft)]">管理后台</Link>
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
