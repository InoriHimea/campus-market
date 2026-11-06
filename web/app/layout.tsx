import type { Metadata, Viewport } from "next";
import { headers } from "next/headers";
import "./globals.css";
import { SessionProvider } from "@/components/session";
import { WidthProvider } from "@/components/layout-pref";

export const metadata: Metadata = {
  title: "校园二手物品交易平台",
  description: "基于 Spring Boot 与 Next.js 的校园二手物品交易平台：校内面交、核销码、担保账本。",
};

export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
  themeColor: "#4f46e5",
};

/**
 * 读取中间件写入的 x-nonce 请求头：读取 headers() 会使该布局下的页面按请求动态渲染，
 * 这是 nonce 方案的前提（静态页面在构建期生成，没有请求头，注入不了 nonce）。
 */
export default async function RootLayout({ children }: { children: React.ReactNode }) {
  await headers();
  return (
    <html lang="zh-CN">
      <body className="min-h-screen font-sans">
        <SessionProvider>
          <WidthProvider>{children}</WidthProvider>
        </SessionProvider>
      </body>
    </html>
  );
}
