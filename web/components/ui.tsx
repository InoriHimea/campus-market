"use client";

import Link from "next/link";
import { useState } from "react";
import { ApiError } from "@/lib/api";
import { useSession } from "@/components/session";

type Tone = "indigo" | "emerald" | "amber" | "rose" | "slate" | "sky";

const badgeTone: Record<Tone, string> = {
  indigo: "bg-indigo-50 text-indigo-700 ring-indigo-200",
  emerald: "bg-emerald-50 text-emerald-700 ring-emerald-200",
  amber: "bg-amber-50 text-amber-800 ring-amber-200",
  rose: "bg-rose-50 text-rose-700 ring-rose-200",
  slate: "bg-slate-100 text-slate-600 ring-slate-200",
  sky: "bg-sky-50 text-sky-700 ring-sky-200",
};

export function Badge({ tone = "slate", children }: { tone?: Tone; children: React.ReactNode }) {
  return <span className={`inline-flex items-center rounded-full px-2 py-0.5 text-xs font-medium ring-1 ring-inset ${badgeTone[tone]}`}>{children}</span>;
}

const ITEM_TONE: Record<string, Tone> = { DRAFT: "indigo", PENDING: "amber", ON_SALE: "emerald", LOCKED: "sky", SOLD: "slate", OFF_SHELF: "slate", REJECTED: "rose" };
const ORDER_TONE: Record<string, Tone> = { PENDING_PAYMENT: "amber", PAID: "indigo", COMPLETED: "emerald", CANCELLED: "slate", REFUNDED: "rose" };

export function StatusBadge({ kind, code, label }: { kind: "item" | "order"; code: string; label: string }) {
  return <Badge tone={(kind === "item" ? ITEM_TONE : ORDER_TONE)[code] ?? "slate"}>{label}</Badge>;
}

type Variant = "primary" | "secondary" | "danger" | "ghost" | "success";
const btnVariant: Record<Variant, string> = {
  primary: "bg-[var(--brand)] text-white hover:bg-[var(--brand-strong)] focus-visible:outline-[var(--brand)]",
  secondary: "bg-white text-slate-700 ring-1 ring-inset ring-slate-300 hover:bg-slate-50 focus-visible:outline-slate-400",
  danger: "bg-rose-600 text-white hover:bg-rose-500 focus-visible:outline-rose-600",
  success: "bg-emerald-600 text-white hover:bg-emerald-500 focus-visible:outline-emerald-600",
  ghost: "text-slate-600 hover:bg-slate-100 focus-visible:outline-slate-400",
};

export function Button({
  variant = "primary", size = "md", className = "", ...rest
}: React.ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant; size?: "sm" | "md" | "lg" }) {
  const sz = { sm: "px-2.5 py-1 text-xs", md: "px-3.5 py-2 text-sm", lg: "px-5 py-2.5 text-base" }[size];
  return (
    <button
      {...rest}
      className={`inline-flex items-center justify-center gap-1.5 rounded-lg font-medium transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 disabled:cursor-not-allowed disabled:opacity-50 ${sz} ${btnVariant[variant]} ${className}`}
    />
  );
}

export const inputCls =
  "block w-full rounded-lg border-0 bg-white px-3 py-2 text-sm text-slate-900 ring-1 ring-inset ring-slate-300 placeholder:text-slate-400 focus:ring-2 focus:ring-inset focus:ring-[var(--brand)]";

export function Field({ label, error, hint, children }: { label: string; error?: string; hint?: string; children: React.ReactNode }) {
  return (
    <label className="block">
      <span className="mb-1 block text-sm font-medium text-slate-700">{label}</span>
      {children}
      {hint && !error && <span className="mt-1 block text-xs text-slate-500">{hint}</span>}
      {error && <span className="mt-1 block text-xs text-rose-600">{error}</span>}
    </label>
  );
}

export function Card({ className = "", children }: { className?: string; children: React.ReactNode }) {
  return <div className={`rounded-xl bg-white p-5 ring-1 ring-slate-200/80 ${className}`}>{children}</div>;
}

export function Empty({ title, hint, action }: { title: string; hint?: string; action?: { href: string; text: string } }) {
  return (
    <div className="flex flex-col items-center rounded-2xl border border-dashed border-slate-300 bg-white/60 px-6 py-14 text-center">
      <div className="mb-3 flex h-12 w-12 items-center justify-center rounded-full bg-slate-100 text-slate-400">
        <svg viewBox="0 0 24 24" className="h-6 w-6" fill="none" stroke="currentColor" strokeWidth="1.6" aria-hidden>
          <path d="M3 7l9-4 9 4-9 4-9-4zM3 7v10l9 4 9-4V7" strokeLinejoin="round" />
        </svg>
      </div>
      <p className="font-medium text-slate-700">{title}</p>
      {hint && <p className="mt-1 text-sm text-slate-500">{hint}</p>}
      {action && <Link href={action.href} className="mt-4 text-sm font-medium text-indigo-600 hover:text-indigo-500">{action.text}</Link>}
    </div>
  );
}

export function Skeleton({ className = "" }: { className?: string }) {
  return <div className={`animate-pulse rounded-lg bg-slate-200/70 ${className}`} />;
}

/** 弹出确认框。危险操作（取消、退款、停用）必须经过它，不用浏览器原生 confirm。 */
export function Confirm({
  open, title, body, confirmText = "确认", danger, onCancel, onConfirm,
}: { open: boolean; title: string; body?: string; confirmText?: string; danger?: boolean; onCancel: () => void; onConfirm: () => void }) {
  if (!open) return null;
  return (
    <div className="fixed inset-0 z-40 flex items-end justify-center bg-slate-900/40 p-4 backdrop-blur-sm sm:items-center" role="dialog" aria-modal="true">
      <div className="w-full max-w-sm animate-rise rounded-2xl bg-white p-6 shadow-xl">
        <h3 className="text-base font-semibold text-slate-900">{title}</h3>
        {body && <p className="mt-2 text-sm text-slate-600">{body}</p>}
        <div className="mt-5 flex justify-end gap-2">
          <Button variant="secondary" onClick={onCancel}>取消</Button>
          <Button variant={danger ? "danger" : "primary"} onClick={onConfirm}>{confirmText}</Button>
        </div>
      </div>
    </div>
  );
}

/**
 * 执行一个会改变数据的动作：忙碌时禁用按钮防重复提交，成功弹 ok 提示并回调刷新，失败把后端的 message 原样弹出。
 * 这是 ≥3 处共用的统一行为（订单、管理端、商品），不是单行包装。
 */
export function useAction() {
  const { toast } = useSession();
  const [busy, setBusy] = useState(false);
  async function run<T>(fn: () => Promise<T>, okText?: string, after?: (r: T) => void) {
    if (busy) return;
    setBusy(true);
    try {
      const r = await fn();
      if (okText) toast("ok", okText);
      after?.(r);
    } catch (e) {
      toast("err", e instanceof ApiError ? e.message : "无法连接服务器");
    } finally {
      setBusy(false);
    }
  }
  return { busy, run };
}

export function Pager({ page, totalPages, onPage }: { page: number; totalPages: number; onPage: (p: number) => void }) {
  if (totalPages <= 1) return null;
  return (
    <div className="mt-6 flex items-center justify-center gap-3 text-sm">
      <Button variant="secondary" size="sm" disabled={page <= 0} onClick={() => onPage(page - 1)}>上一页</Button>
      <span className="text-slate-500">{page + 1} / {totalPages}</span>
      <Button variant="secondary" size="sm" disabled={page >= totalPages - 1} onClick={() => onPage(page + 1)}>下一页</Button>
    </div>
  );
}
