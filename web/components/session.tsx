"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";
import { api, ApiError, logout as apiLogout, type Me } from "@/lib/api";

type ToastKind = "ok" | "err" | "info";
interface Toast { id: number; kind: ToastKind; text: string }

interface Ctx {
  me: Me | null;
  ready: boolean;
  refresh: () => Promise<Me | null>;
  signOut: () => Promise<void>;
  toast: (kind: ToastKind, text: string) => void;
}

const SessionCtx = createContext<Ctx | null>(null);

export function useSession(): Ctx {
  const c = useContext(SessionCtx);
  if (!c) throw new Error("useSession 必须在 SessionProvider 内使用");
  return c;
}

/** 会话由后端 Cookie 持有；这里只缓存 /api/auth/me 的结果，401 即未登录。 */
export function SessionProvider({ children }: { children: React.ReactNode }) {
  const [me, setMe] = useState<Me | null>(null);
  const [ready, setReady] = useState(false);
  const [toasts, setToasts] = useState<Toast[]>([]);

  const refresh = useCallback(async () => {
    try {
      const m = await api.get<Me>("/api/auth/me");
      setMe(m);
      return m;
    } catch (e) {
      if (!(e instanceof ApiError) || e.status !== 401) throw e;
      setMe(null);
      return null;
    } finally {
      setReady(true);
    }
  }, []);

  useEffect(() => {
    refresh().catch(() => setReady(true));
  }, [refresh]);

  const toast = useCallback((kind: ToastKind, text: string) => {
    const id = Date.now() + Math.random();
    setToasts((t) => [...t, { id, kind, text }]);
    setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), 4200);
  }, []);

  useEffect(() => {
    const denied = (event: Event) => {
      toast("err", (event as CustomEvent<string>).detail);
      refresh().catch(() => toast("err", "权限已变更，无法刷新会话，请重新登录"));
    };
    window.addEventListener("session-permission-denied", denied);
    return () => window.removeEventListener("session-permission-denied", denied);
  }, [refresh, toast]);

  const signOut = useCallback(async () => {
    await apiLogout();
    setMe(null);
  }, []);

  const value = useMemo(() => ({ me, ready, refresh, signOut, toast }), [me, ready, refresh, signOut, toast]);

  const tone: Record<ToastKind, string> = {
    ok: "border-emerald-200 bg-emerald-50 text-emerald-900",
    err: "border-rose-200 bg-rose-50 text-rose-900",
    info: "border-indigo-200 bg-indigo-50 text-indigo-900",
  };

  return (
    <SessionCtx.Provider value={value}>
      {children}
      <div className="pointer-events-none fixed inset-x-0 top-4 z-50 flex flex-col items-center gap-2 px-4" aria-live="polite">
        {toasts.map((t) => (
          <div key={t.id} className={`pointer-events-auto max-w-md animate-rise rounded-xl border px-4 py-2.5 text-sm shadow-lg ${tone[t.kind]}`}>
            {t.text}
          </div>
        ))}
      </div>
    </SessionCtx.Provider>
  );
}
