import type { DayPoint } from "@/lib/api";

/**
 * 纯 SVG 图表，不依赖图表库。严格 CSP 禁止 style 属性，所以宽度、坐标全部用 SVG 属性表达。
 * 每个数据点都带 <title>，鼠标悬停显示精确值；所有数字都直接来自接口，组件内不做任何估算。
 */

const W = 640;
const H = 220;
const PAD = { l: 40, r: 16, t: 14, b: 28 };

/**
 * 计数型纵轴：取整数步长，使 3 条刻度线（0、step、2*step）都落在整数上。
 * 不能用 niceMax(v) 的一半当中间刻度：v=4 时 niceMax=5，中间刻度 2.5 四舍五入成 3，标签与网格线位置就对不上了。
 */
export function TrendChart({ data }: { data: DayPoint[] }) {
  const step = Math.max(1, Math.ceil(Math.max(1, ...data.map((d) => Math.max(d.newOrders, d.completedOrders))) / 2));
  const maxY = step * 2;
  const iw = W - PAD.l - PAD.r;
  const ih = H - PAD.t - PAD.b;
  const x = (i: number) => PAD.l + (data.length === 1 ? iw / 2 : (i * iw) / (data.length - 1));
  const y = (v: number) => PAD.t + ih - (v / maxY) * ih;
  const series = [
    { key: "new", stroke: "#6366f1", fill: "#6366f1", pick: (d: DayPoint) => d.newOrders, label: "新订单" },
    { key: "done", stroke: "#10b981", fill: "#10b981", pick: (d: DayPoint) => d.completedOrders, label: "完成订单" },
  ];
  return (
    <svg viewBox={`0 0 ${W} ${H}`} className="h-auto w-full" role="img" aria-label="近期订单趋势">
      {[0, step, maxY].map((t) => (
        <g key={t}>
          <line x1={PAD.l} x2={W - PAD.r} y1={y(t)} y2={y(t)} stroke="#e2e8f0" strokeDasharray={t === 0 ? undefined : "3 4"} />
          <text x={PAD.l - 8} y={y(t) + 4} textAnchor="end" fontSize="11" fill="#94a3b8">{t}</text>
        </g>
      ))}
      {data.map((d, i) => (i % 2 === 0 || data.length < 8) && (
        <text key={d.day} x={x(i)} y={H - 8} textAnchor="middle" fontSize="10" fill="#94a3b8">{d.day.slice(5)}</text>
      ))}
      {series.map((s) => (
        <g key={s.key}>
          <polyline fill="none" stroke={s.stroke} strokeWidth="2.2" strokeLinejoin="round" strokeLinecap="round"
            points={data.map((d, i) => `${x(i)},${y(s.pick(d))}`).join(" ")} />
          {data.map((d, i) => (
            <circle key={d.day} cx={x(i)} cy={y(s.pick(d))} r="3.2" fill="#fff" stroke={s.stroke} strokeWidth="2">
              <title>{`${d.day} ${s.label} ${s.pick(d)}`}</title>
            </circle>
          ))}
        </g>
      ))}
    </svg>
  );
}

/** 水平条形：条长用 SVG rect 的 width 属性，最长的占满。 */
export function BarList({ items }: { items: { label: string; value: number; color?: string }[] }) {
  const max = Math.max(1, ...items.map((i) => i.value));
  if (items.length === 0) return <p className="text-sm text-slate-400">暂无数据</p>;
  return (
    <ul className="space-y-2.5">
      {items.map((it) => (
        <li key={it.label}>
          <div className="mb-1 flex justify-between text-xs text-slate-600"><span>{it.label}</span><span className="font-medium text-slate-900">{it.value}</span></div>
          <svg viewBox="0 0 100 6" preserveAspectRatio="none" className="h-1.5 w-full" aria-hidden>
            <rect width="100" height="6" rx="3" fill="#f1f5f9" />
            <rect width={(it.value / max) * 100} height="6" rx="3" fill={it.color ?? "#6366f1"}><title>{`${it.label} ${it.value}`}</title></rect>
          </svg>
        </li>
      ))}
    </ul>
  );
}
