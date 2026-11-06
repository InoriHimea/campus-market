"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { RequireLogin } from "@/components/RequireLogin";
import { useSession } from "@/components/session";
import { Logo } from "@/components/Logo";
import { WidthToggle, useWidth } from "@/components/layout-pref";
import { adminPagePermissions, hasPermission } from "@/lib/api";

const nav = [
  { href: "/admin", text: "仪表盘", icon: "M3 13h8V3H3v10zm0 8h8v-6H3v6zm10 0h8V11h-8v10zm0-18v6h8V3h-8z" },
  { href: "/admin/items", text: "商品审核", icon: "M9 12l2 2 4-4m6 2a9 9 0 11-18 0 9 9 0 0118 0z" },
  { href: "/admin/moderation", text: "内容风控", icon: "M12 3l8 4v5c0 5-8 9-8 9s-8-4-8-9V7l8-4zM9 12l2 2 4-4" },
  { href: "/admin/reports", text: "举报处理", icon: "M12 3l8 4v5c0 5-8 9-8 9s-8-4-8-9V7l8-4z" },
  { href: "/admin/appeals", text: "申诉处理", icon: "M9 12l2 2 4-4M12 3l8 4v5c0 5-8 9-8 9s-8-4-8-9V7l8-4z" },
  { href: "/admin/seller-applications", text: "卖家审核", icon: "M16 7a4 4 0 11-8 0 4 4 0 018 0zM12 14a7 7 0 00-7 7h14a7 7 0 00-7-7z" },
  { href: "/admin/users", text: "用户管理", icon: "M17 20h5v-2a4 4 0 00-5-3.87M9 20H4v-2a4 4 0 015-3.87m6-5.13a4 4 0 11-8 0 4 4 0 018 0z" },
  { href: "/admin/categories", text: "分类管理", icon: "M7 7h.01M7 3h5l9 9-7 7-9-9V5a2 2 0 012-2z" },
  { href: "/admin/meetups", text: "面交点", icon: "M17.66 16.66L12 22l-5.66-5.34a8 8 0 1111.32 0zM12 13a2 2 0 100-4 2 2 0 000 4z" },
  { href: "/admin/announcements", text: "公告", icon: "M11 5.88V19a1 1 0 01-1.6.8L5 16H3a1 1 0 01-1-1V9a1 1 0 011-1h2l4.4-3.8A1 1 0 0111 5.9zM15 9a3 3 0 010 6" },
  { href: "/admin/ledger", text: "担保账本", icon: "M12 8c-1.66 0-3 .9-3 2s1.34 2 3 2 3 .9 3 2-1.34 2-3 2m0-8V6m0 12v-2m9-4a9 9 0 11-18 0 9 9 0 0118 0z" },
  { href: "/admin/audit", text: "操作审计", icon: "M9 5H7a2 2 0 00-2 2v12a2 2 0 002 2h10a2 2 0 002-2V7a2 2 0 00-2-2h-2M9 5a2 2 0 002 2h2a2 2 0 002-2M9 5a2 2 0 012-2h2a2 2 0 012 2" },
  { href: "/admin/integration", text: "外部接口", icon: "M8 9l-4 3 4 3M16 9l4 3-4 3M13 5l-2 14" },
  { href: "/admin/operations", text: "运营统计", icon: "M4 20V10m8 10V4m8 16v-7" },
];

export default function AdminLayout({ children }: { children: React.ReactNode }) {
  const path = usePathname();
  const router = useRouter();
  const { me, signOut } = useSession();
  const { width } = useWidth();
  const [open, setOpen] = useState(false);

  // 路由变化后自动收起抽屉（移动端点完链接不应继续盖住页面）
  useEffect(() => setOpen(false), [path]);

  const sidebar = (
    <>
      <Link href="/" className="mb-6 flex items-center gap-2 px-2 text-white">
        <Logo suffix="ADMIN CONSOLE" dark />
      </Link>
      <nav className="flex flex-col gap-1">
        {nav.filter((n) => hasPermission(me, adminPagePermissions[n.href])).map((n) => {
          const active = n.href === "/admin" ? path === "/admin" : path.startsWith(n.href);
          return (
            <Link key={n.href} href={n.href}
              className={`flex items-center gap-2.5 rounded-lg px-3 py-2.5 text-sm transition ${active ? "bg-slate-800 text-white" : "text-slate-400 hover:bg-slate-800/60 hover:text-white"}`}>
              <svg viewBox="0 0 24 24" className="h-4 w-4 shrink-0" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden><path d={n.icon} /></svg>
              {n.text}
            </Link>
          );
        })}
      </nav>
      <div className="mt-auto border-t border-slate-800 px-2 pt-4 text-xs">
        <p className="text-slate-400">{me?.nickname ?? "—"}（{me?.adminRole ?? "管理员"}）</p>
        <button className="mt-2 text-slate-400 hover:text-white" onClick={async () => { await signOut(); router.push("/"); }}>退出登录</button>
      </div>
    </>
  );

  return (
    <div className="min-h-screen bg-slate-50">
      {/* 移动端顶栏：桌面端由侧栏承担，这里只在 md 以下出现 */}
      <header className="sticky top-0 z-30 flex h-14 items-center gap-3 border-b border-slate-800 bg-slate-900 px-4 text-white lg:hidden">
        <button className="rounded-lg p-2 hover:bg-slate-800" aria-label="打开导航" aria-expanded={open} onClick={() => setOpen(true)}>
          <svg viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="1.8"><path d="M4 7h16M4 12h16M4 17h16" strokeLinecap="round" /></svg>
        </button>
        <Link href="/admin"><Logo suffix="ADMIN CONSOLE" dark /></Link>
        <Link href="/" className="ml-auto text-xs text-slate-400 hover:text-white">返回商城</Link>
      </header>

      <div className="lg:grid lg:grid-cols-[232px_1fr]">
        <aside className="hidden bg-slate-900 px-3 py-5 lg:sticky lg:top-0 lg:flex lg:h-screen lg:flex-col">
          {sidebar}
        </aside>

        {open && (
          <div className="fixed inset-0 z-40 lg:hidden">
            <div className="absolute inset-0 bg-slate-900/50 backdrop-blur-sm" onClick={() => setOpen(false)} aria-hidden />
            <aside className="relative flex h-full w-64 flex-col bg-slate-900 px-3 py-5 text-slate-300 shadow-2xl">
              <button className="absolute right-3 top-3 rounded-lg p-1.5 text-slate-400 hover:bg-slate-800 hover:text-white" aria-label="关闭导航" onClick={() => setOpen(false)}>
                <svg viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="1.8"><path d="M6 6l12 12M18 6L6 18" strokeLinecap="round" /></svg>
              </button>
              {sidebar}
            </aside>
          </div>
        )}

        <main className={`min-w-0 px-4 py-5 sm:px-5 sm:py-6 lg:px-8 ${width === "wide" ? "max-w-none" : "mx-auto w-full max-w-6xl"}`}>
          <div className="mb-4 hidden justify-end lg:flex">
            <WidthToggle />
          </div>
          <RequireLogin admin>{hasPermission(me, adminPagePermissions[path]) ? children : <section role="alert" className="rounded-xl border border-rose-200 bg-white p-5"><h1 className="text-xl font-bold">无权访问</h1><p className="mt-2 text-sm text-slate-600">当前管理员角色没有此页面的权限。请联系超级管理员调整权限。</p><Link href="/admin" className="mt-4 inline-block text-indigo-700">返回仪表盘</Link></section>}</RequireLogin>
        </main>
      </div>
    </div>
  );
}
