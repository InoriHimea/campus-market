"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";

/**
 * 内容宽度偏好：标准宽度按阅读行宽居中（约 1152px），宽屏占满可视宽度。
 * 存在 localStorage，刷新与前后台切换后都保持；首帧用标准宽度渲染，读到偏好后再切换，
 * 避免服务端渲染与客户端不一致（宽屏与否不影响首屏可用性）。
 */
export type Width = "standard" | "wide";

const KEY = "campus-market.width";

interface Ctx {
  width: Width;
  setWidth: (w: Width) => void;
  toggle: () => void;
}

const WidthCtx = createContext<Ctx | null>(null);

export function useWidth(): Ctx {
  const c = useContext(WidthCtx);
  if (!c) throw new Error("useWidth 必须在 WidthProvider 内使用");
  return c;
}

export function WidthProvider({ children }: { children: React.ReactNode }) {
  const [width, setWidthState] = useState<Width>("standard");

  useEffect(() => {
    try {
      const v = window.localStorage.getItem(KEY);
      if (v === "wide" || v === "standard") setWidthState(v);
    } catch {
      // 隐私模式下 localStorage 可能抛异常，按默认宽度继续
    }
  }, []);

  const setWidth = useCallback((w: Width) => {
    setWidthState(w);
    try {
      window.localStorage.setItem(KEY, w);
    } catch {
      // 存不了就只在本次会话生效
    }
  }, []);

  const toggle = useCallback(() => setWidthState((w) => {
    const next: Width = w === "standard" ? "wide" : "standard";
    try {
      window.localStorage.setItem(KEY, next);
    } catch {
      // 同上
    }
    return next;
  }), []);

  const value = useMemo(() => ({ width, setWidth, toggle }), [width, setWidth, toggle]);
  return <WidthCtx.Provider value={value}>{children}</WidthCtx.Provider>;
}

/** 页面内容容器的宽度类，商店与后台共用同一套定义，保证两处切换后视觉一致。 */
export function containerCls(width: Width): string {
  return width === "wide"
    ? "mx-auto w-full max-w-none px-4 md:px-8 2xl:px-14"
    : "mx-auto w-full max-w-6xl px-4";
}

export function WidthToggle({ dark = false, className = "" }: { dark?: boolean; className?: string }) {
  const { width, setWidth } = useWidth();
  const base = "flex items-center gap-1 rounded-lg p-1";
  const idle = dark ? "text-slate-400 hover:text-white" : "text-slate-500 hover:text-slate-900";
  const active = dark ? "bg-slate-700 text-white" : "bg-white text-slate-900 shadow-sm ring-1 ring-slate-200";
  return (
    <div className={`${base} ${dark ? "bg-slate-800/70" : "bg-slate-100"} ${className}`} role="group" aria-label="内容宽度">
      <button type="button" aria-pressed={width === "standard"} title="标准宽度" onClick={() => setWidth("standard")}
        className={`rounded-md p-1.5 transition ${width === "standard" ? active : idle}`}>
        <svg viewBox="0 0 24 24" className="h-4 w-4" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round">
          <rect x="6" y="4" width="12" height="16" rx="1.5" /><path d="M9 8h6M9 12h6M9 16h4" />
        </svg>
      </button>
      <button type="button" aria-pressed={width === "wide"} title="宽屏" onClick={() => setWidth("wide")}
        className={`rounded-md p-1.5 transition ${width === "wide" ? active : idle}`}>
        <svg viewBox="0 0 24 24" className="h-4 w-4" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round">
          <rect x="2" y="5" width="20" height="14" rx="1.5" /><path d="M6 9h12M6 13h12M6 17h7" />
        </svg>
      </button>
    </div>
  );
}
