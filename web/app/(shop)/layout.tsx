"use client";

import { ShopNav } from "@/components/ShopNav";
import { containerCls, useWidth } from "@/components/layout-pref";

export default function ShopLayout({ children }: { children: React.ReactNode }) {
  const { width } = useWidth();
  return (
    <>
      <ShopNav />
      <main className={`${containerCls(width)} min-h-[70vh] py-5 sm:py-8`}>{children}</main>
      <footer className={`${containerCls(width)} border-t border-slate-200 pb-8 pt-6 text-center text-xs leading-6 text-slate-500`}>
        校园二手物品交易平台 · 毕业设计演示系统 · 支付为模拟支付，不产生真实扣款
      </footer>
    </>
  );
}
