"use client";

import { usePathname, useRouter } from "next/navigation";
import { useEffect } from "react";
import { useSession } from "@/components/session";
import { Skeleton } from "@/components/ui";

/** 需要登录的页面外壳：会话还没确认时显示骨架，确认未登录则带着当前路径跳转登录页。 */
export function RequireLogin({ admin, children }: { admin?: boolean; children: React.ReactNode }) {
  const { me, ready } = useSession();
  const router = useRouter();
  const path = usePathname();

  useEffect(() => {
    if (ready && !me) router.replace(`/login?next=${encodeURIComponent(path)}`);
  }, [ready, me, router, path]);

  if (!ready || !me) return <Skeleton className="h-64" />;
  if (admin && me.role !== "ADMIN") {
    return <p className="rounded-xl bg-amber-50 p-4 text-sm text-amber-800">当前账号不是管理员，无权访问此页面。</p>;
  }
  return <>{children}</>;
}
