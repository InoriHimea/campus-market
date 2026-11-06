/**
 * 平台标志。图形是“两段首尾相接的弧 + 缺口处箭头”的回路，表示闲置在校园里流转；
 * 中心是价签，对应面交成交。纯内联 SVG：不额外发请求，深浅两种底色下都只用一个白图形。
 */
export function LogoMark({ className = "h-7 w-7", dark = false }: { className?: string; dark?: boolean }) {
  return (
    <span
      className={`inline-flex shrink-0 items-center justify-center rounded-lg bg-gradient-to-br from-indigo-500 via-violet-500 to-fuchsia-500 ${dark ? "ring-1 ring-white/15" : ""} ${className}`}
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

/** 标志 + 字标。admin 用 dark=false 放在深色侧栏上时仍用同一种渐变底，靠 ring 与底色区分。 */
export function Logo({ suffix, dark = false, className = "" }: { suffix?: string; dark?: boolean; className?: string }) {
  return (
    <span className={`flex items-center gap-2 ${className}`}>
      <LogoMark dark={dark} />
      <span className="flex flex-col leading-none">
        <span className="text-[15px] font-semibold tracking-tight">校园二手</span>
        <span className={`mt-0.5 text-[9px] font-medium uppercase tracking-[0.16em] ${dark ? "text-white/45" : "text-slate-400"}`}>
          {suffix ?? "CAMPUS MARKET"}
        </span>
      </span>
    </span>
  );
}
