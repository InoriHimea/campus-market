import type { ModerationHit } from "@/lib/api";

export function ModerationEvidence({ hits }: { hits: ModerationHit[] }) {
  if (!hits.length) return null;
  return (
    <ul aria-label="审核命中证据" className="space-y-1 break-words rounded-lg bg-amber-50 p-3 text-sm text-amber-900">
      {hits.map((hit, i) => <li key={i}><b>{hit.rule}</b> · {hit.risk}：<span className="whitespace-pre-wrap">{hit.excerpt}</span></li>)}
    </ul>
  );
}
