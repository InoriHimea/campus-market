/**
 * 平台标志。图形是“两段首尾相接的弧 + 缺口处箭头”的回路，表示闲置在校园里流转；
 * 中心是价签，对应面交成交。纯内联 SVG：不额外发请求，深浅两种底色下都只用一个白图形。
 */
export function LogoMark({ className = "h-7 w-7", dark = false }: { className?: string; dark?: boolean }) {
  return (
    <span
      className={`inline-flex shrink-0 items-center justify-center rounded-lg bg-[var(--brand)] ${dark ? "ring-1 ring-white/15" : ""} ${className}`}
      aria-hidden="true"
    >
      <svg viewBox="0 0 48 48" className="h-[86%] w-[86%]" fill="none">
        <g stroke="#fff" strokeWidth="3.2" strokeLinecap="round">
          <path d="M9.51 20.12A15 15 0 0 1 38.49 20.12" />
          <path d="M38.49 27.88A15 15 0 0 1 9.51 27.88" />
        </g>
        <g fill="#fff">
          <path d="M39.5 23.88L35.33 19.52L40.93 18.01Z" />
          <path d="M8.5 24.12L12.67 28.48L7.07 29.99Z" />
        </g>
        <path fill="#fff" fillRule="evenodd" d="M24 17.6L30.2 23.8L24 30L17.8 23.8Z M24 19.6a1.4 1.4 0 1 1 0 2.8a1.4 1.4 0 1 1 0-2.8Z" />
      </svg>
    </span>
  );
}

/** 标志 + 字标。dark 用于深色背景，品牌色保持一致。 */
export function Logo({ suffix, dark = false, className = "" }: { suffix?: string; dark?: boolean; className?: string }) {
  return (
    <span className={`flex items-center gap-2 ${className}`}>
      <LogoMark dark={dark} />
      <span className="flex flex-col leading-none">
        <span className="text-[15px] font-semibold tracking-tight">校园二手</span>
        <span className={`mt-0.5 text-[10px] font-normal tracking-wide ${dark ? "text-white/45" : "text-slate-400"}`}>
          {suffix ?? "闲置流转，校内面交"}
        </span>
      </span>
    </span>
  );
}
