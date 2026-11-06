"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { RequireLogin } from "@/components/RequireLogin";
import { useSession } from "@/components/session";
import { Logo, LogoMark } from "@/components/Logo";
import { WidthToggle, useWidth } from "@/components/layout-pref";
import { adminPagePermissions, hasPermission } from "@/lib/api";
import "./admin.css";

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

const groups = [
  { title: "工作概览", paths: ["/admin", "/admin/operations"] },
  { title: "审核与治理", paths: ["/admin/items", "/admin/seller-applications", "/admin/moderation", "/admin/reports", "/admin/appeals"] },
  { title: "校园运营", paths: ["/admin/users", "/admin/categories", "/admin/meetups", "/admin/announcements"] },
  { title: "财务与系统", paths: ["/admin/ledger", "/admin/audit", "/admin/integration"] },
];

export default function AdminLayout({ children }: { children: React.ReactNode }) {
  const path = usePathname();
  const router = useRouter();
  const { me, signOut } = useSession();
  const { width } = useWidth();
  const [open, setOpen] = useState(false);
  const [collapsed, setCollapsed] = useState(false);
  const drawer = useRef<HTMLElement>(null);
  const menuButton = useRef<HTMLButtonElement>(null);
  const current = nav.find((n) => n.href === path) ?? nav.find((n) => n.href !== "/admin" && path.startsWith(`${n.href}/`));
  const currentGroup = groups.find((group) => group.paths.includes(current?.href ?? ""));

  useEffect(() => setOpen(false), [path]);
  useEffect(() => {
    if (!open) return;
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    drawer.current?.querySelector<HTMLButtonElement>("button")?.focus();
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") setOpen(false);
      if (event.key !== "Tab") return;
      const elements = drawer.current?.querySelectorAll<HTMLElement>('a[href], button:not([disabled])');
      if (!elements?.length) return;
      const first = elements[0];
      const last = elements[elements.length - 1];
      if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last.focus(); }
      else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus(); }
    };
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.body.style.overflow = previousOverflow;
      document.removeEventListener("keydown", onKeyDown);
      menuButton.current?.focus();
    };
  }, [open]);

  useEffect(() => {
    const timers = new Map<HTMLElement, number>();
    const onScroll = (event: Event) => {
      const target = event.target;
      if (!(target instanceof HTMLElement) || !target.matches(".admin-content, .admin-desktop-nav nav, #admin-drawer nav")) return;
      window.clearTimeout(timers.get(target));
      target.dataset.scrolling = "true";
      timers.set(target, window.setTimeout(() => {
        delete target.dataset.scrolling;
        timers.delete(target);
      }, 800));
    };
    document.addEventListener("scroll", onScroll, { capture: true, passive: true });
    return () => {
      document.removeEventListener("scroll", onScroll, true);
      timers.forEach((timer, target) => { window.clearTimeout(timer); delete target.dataset.scrolling; });
    };
  }, []);

  const sidebar = (
    <>
      <Link href="/" className="admin-brand mb-5 block px-2"><span className="admin-full"><Logo suffix="管理工作台" /></span><span className="admin-mini"><LogoMark /></span></Link>
      <nav aria-label="管理导航" className="min-h-0 flex-1 space-y-4 overflow-y-auto pb-5">
        {groups.map((group) => {
          const links = group.paths.flatMap((href) => nav.filter((n) => n.href === href && hasPermission(me, adminPagePermissions[n.href])));
          if (!links.length) return null;
          return <section key={group.title}>
            <h2 className="mb-1 px-3 text-[11px] font-medium tracking-wider text-slate-400">{group.title}</h2>
            <div className="space-y-0.5">{links.map((n) => {
              const active = n.href === "/admin" ? path === "/admin" : path === n.href || path.startsWith(`${n.href}/`);
              return <Link key={n.href} href={n.href} title={n.text} aria-label={n.text} aria-current={active ? "page" : undefined}
                className={`flex items-center gap-2.5 rounded-md px-3 py-2 text-sm transition-colors ${active ? "bg-[var(--brand-soft)] font-semibold text-[var(--brand)]" : "text-slate-600 hover:bg-slate-100 hover:text-slate-900"}`}>
                <svg viewBox="0 0 24 24" className="h-4 w-4 shrink-0" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden><path d={n.icon} /></svg>
                <span className="admin-label">{n.text}</span>
              </Link>;
            })}</div>
          </section>;
        })}
      </nav>
      <div className="admin-account shrink-0 border-t border-slate-200 px-2 pt-4">
        <div className="flex min-w-0 items-center gap-2.5">
          <span aria-hidden className="flex h-9 w-9 shrink-0 items-center justify-center rounded-md bg-[var(--brand-soft)] text-sm font-semibold text-[var(--brand)]">{me?.nickname?.slice(0, 1) ?? "—"}</span>
          <div className="min-w-0"><p className="truncate text-sm font-medium text-slate-800">{me?.nickname ?? "—"}</p><p className="truncate text-xs text-slate-500">{me?.adminRole ?? "—"}</p></div>
        </div>
        <div className="mt-3 flex items-center justify-between text-xs text-slate-500">
          <Link href="/" className="py-1 hover:text-[var(--brand)]">返回商城</Link>
          <button className="py-1 hover:text-rose-700" onClick={async () => { await signOut(); router.push("/"); }}>退出登录</button>
        </div>
      </div>
    </>
  );

  return (
    <div className="admin-workspace min-h-screen bg-slate-50 text-slate-900">
      <header className="sticky top-0 z-30 flex h-14 items-center gap-2 border-b border-slate-200 bg-white px-3 lg:hidden">
        <button ref={menuButton} className="rounded-md p-2 text-slate-600 hover:bg-slate-100" aria-label="打开导航" aria-expanded={open} aria-controls="admin-drawer" onClick={() => setOpen(true)}>
          <svg viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden><path d="M4 7h16M4 12h16M4 17h16" strokeLinecap="round" /></svg>
        </button>
        <Link href="/admin" className="min-w-0"><Logo suffix="管理工作台" /></Link>
        <Link href="/" className="ml-auto shrink-0 text-xs text-slate-500">返回商城</Link>
      </header>
      <div className={`admin-frame ${collapsed ? "is-collapsed" : ""}`}>
        <aside className="admin-desktop-nav hidden lg:flex">{sidebar}<button className="admin-collapse" aria-label={collapsed ? "展开侧栏" : "收起侧栏"} aria-expanded={!collapsed} onClick={() => setCollapsed(!collapsed)}><span aria-hidden>{collapsed ? "»" : "«"}</span><span className="admin-label">收起侧栏</span></button></aside>
        {open && <div className="fixed inset-0 z-40 lg:hidden">
          <div className="absolute inset-0 bg-slate-900/30" onClick={() => setOpen(false)} aria-hidden />
          <aside ref={drawer} id="admin-drawer" role="dialog" aria-modal="true" aria-label="管理导航" className="relative flex h-full w-72 max-w-[85vw] flex-col border-r border-slate-200 bg-white px-3 py-5">
            <button className="absolute right-3 top-3 rounded-md p-2 text-slate-500 hover:bg-slate-100" aria-label="关闭导航" onClick={() => setOpen(false)}>
              <svg viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden><path d="M6 6l12 12M18 6L6 18" strokeLinecap="round" /></svg>
            </button>
            {sidebar}
          </aside>
        </div>}
        <div className="admin-stage min-w-0">
          <header className="admin-toolbar flex min-h-14 flex-wrap items-center justify-between gap-2 px-4 py-3 sm:px-6">
            <nav aria-label="页面路径" className="flex min-w-0 flex-wrap items-center gap-2 text-xs text-slate-500">
              <Link href="/admin" className="hover:text-[var(--brand)]">管理工作台</Link><span aria-hidden>/</span>
              {currentGroup && <><span>{currentGroup.title}</span><span aria-hidden>/</span></>}
              <span aria-current="page" className="font-medium text-slate-800">{current?.text ?? "管理页面"}</span>
            </nav>
            <div className="flex items-center gap-4"><Link href="/" className="hidden text-sm text-slate-600 sm:inline">返回商城</Link><span className="hidden text-xs text-slate-500 md:inline">{me?.nickname} / {me?.adminRole}</span><WidthToggle /></div>
          </header>
          <main className="admin-content min-w-0">
            <div className={`px-4 py-5 sm:px-6 sm:py-6 ${width === "wide" ? "w-full" : "mx-auto w-full max-w-6xl"}`}>
            <RequireLogin admin>{hasPermission(me, adminPagePermissions[path]) ? children : <section role="alert" className="rounded-lg border border-rose-200 bg-white p-5"><h1 className="text-xl font-bold">无权访问</h1><p className="mt-2 text-sm text-slate-600">当前管理员角色没有此页面的权限。请联系超级管理员调整权限。</p><Link href="/admin" className="mt-4 inline-block text-[var(--brand)]">返回仪表盘</Link></section>}</RequireLogin>
            </div>
          </main>
        </div>
      </div>
    </div>
  );
}
