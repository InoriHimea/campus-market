import type { NextConfig } from "next";

/**
 * 浏览器只面对 Next.js 这一个源：/api 与 /uploads 由 rewrites 转发到 Spring Boot。
 * 这样会话 Cookie 与 CSRF 令牌都是同源的，不需要 CORS，也不需要把令牌放进 localStorage（那会让 XSS 能偷走会话）。
 */
const backend = process.env.BACKEND_URL ?? "http://127.0.0.1:8088";

const config: NextConfig = {
  poweredByHeader: false,
  async rewrites() {
    return [
      { source: "/api/:path*", destination: `${backend}/api/:path*` },
      { source: "/uploads/:path*", destination: `${backend}/uploads/:path*` },
    ];
  },
};

export default config;
