"use client";

import { Suspense, useEffect, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { api, type Announcement, type Category, type ItemCard, type Page } from "@/lib/api";
import { ItemCardView } from "@/components/ItemCardView";
import { Button, Empty, inputCls, Pager, Skeleton } from "@/components/ui";

function Home() {
  const sp = useSearchParams();
  const router = useRouter();
  const [cats, setCats] = useState<Category[]>([]);
  const [notes, setNotes] = useState<Announcement[]>([]);
  const [data, setData] = useState<Page<ItemCard> | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [q, setQ] = useState(sp.get("q") ?? "");

  const category = sp.get("category");
  const sort = sp.get("sort") ?? "";
  const min = sp.get("min") ?? "";
  const max = sp.get("max") ?? "";
  const page = Number(sp.get("page") ?? 0);
  const query = sp.get("q") ?? "";

  useEffect(() => {
    api.get<Category[]>("/api/categories").then(setCats).catch(() => {});
    api.get<Announcement[]>("/api/announcements").then(setNotes).catch(() => {});
  }, []);

  useEffect(() => {
    const p = new URLSearchParams();
    if (category) p.set("category", category);
    if (query) p.set("q", query);
    if (sort) p.set("sort", sort);
    if (min) p.set("min", min);
    if (max) p.set("max", max);
    p.set("page", String(page));
    setData(null);
    api.get<Page<ItemCard>>(`/api/items?${p}`).then(setData).catch((e) => setErr(e.message));
  }, [category, query, sort, min, max, page]);

  function go(patch: Record<string, string | null>) {
    const p = new URLSearchParams(sp.toString());
    for (const [k, v] of Object.entries(patch)) (v ? p.set(k, v) : p.delete(k));
    if (!("page" in patch)) p.delete("page");
    router.push(`/?${p}`);
  }

  return (
    <div className="space-y-3 sm:space-y-5">
      <section className="border-b border-slate-200 pb-3 sm:pb-5">
        <div className="mb-3 flex flex-wrap items-end justify-between gap-1 sm:gap-3">
          <div><p className="mb-1 text-xs font-medium tracking-widest text-[var(--brand)]">校园闲置 · 就近交易</p><h1 className="text-2xl font-semibold tracking-tight text-slate-900 sm:text-3xl">发现校园里的好物</h1></div>
          <p className="text-xs leading-6 text-slate-500">校内面交，当面验货 · 核销确认后放款</p>
        </div>
        <form className="flex gap-2 rounded-xl border border-slate-200 bg-white p-2" onSubmit={(e) => { e.preventDefault(); go({ q: q.trim() || null }); }}>
          <input aria-label="搜索商品" value={q} onChange={(e) => setQ(e.target.value)} placeholder="搜索教材、数码、生活用品…" className="min-w-0 flex-1 rounded-lg bg-transparent px-2 py-2 text-sm text-slate-900 outline-none focus:ring-2 focus:ring-[var(--brand)] sm:px-3" />
          <Button type="submit">搜索</Button>
        </form>
      </section>
      {notes.length > 0 && (
        <aside aria-label="校园公告" className="divide-y divide-slate-200 rounded-lg border border-slate-200 bg-white px-4">
          {notes.map((n) => (
            <details key={n.id} className="group py-2">
              <summary className="cursor-pointer truncate text-sm font-medium text-slate-800 marker:text-[var(--brand)]"><span className="mr-2 text-xs font-medium text-[var(--brand)]">公告</span>{n.title}</summary>
              <p className="mt-2 whitespace-pre-wrap break-words pb-1 text-xs leading-6 text-slate-600">{n.content}</p>
            </details>
          ))}
        </aside>
      )}
      <section aria-label="商品筛选" className="space-y-2 sm:space-y-4">
        <div className="flex flex-wrap items-center gap-2">
          <button aria-pressed={!category} onClick={() => go({ category: null })} className={`rounded-lg px-3.5 py-2 text-sm transition ${!category ? "bg-[var(--brand)] text-white" : "bg-white text-slate-600 hover:bg-slate-100"}`}>全部商品</button>
          {cats.map((c) => <button key={c.id} aria-pressed={category === String(c.id)} onClick={() => go({ category: String(c.id) })} className={`rounded-lg px-3.5 py-2 text-sm transition ${category === String(c.id) ? "bg-[var(--brand)] text-white" : "bg-white text-slate-600 hover:bg-slate-100"}`}>{c.name}</button>)}
        </div>
        <div className="flex flex-wrap items-center justify-between gap-2 border-t border-slate-200 pt-2 sm:pt-4">
          <h2 className="text-base font-semibold text-slate-900">{query ? `“${query}”的搜索结果` : "在售好物"}</h2>
          <div className="flex w-full flex-wrap items-center gap-2 text-sm sm:w-auto">
            <input key={`min-${min}`} aria-label="最低价" defaultValue={min} placeholder="最低价" inputMode="decimal" className={`${inputCls} !w-20 sm:!w-24`} onBlur={(e) => e.target.value !== min && go({ min: e.target.value || null })} />
            <span className="text-slate-400">–</span>
            <input key={`max-${max}`} aria-label="最高价" defaultValue={max} placeholder="最高价" inputMode="decimal" className={`${inputCls} !w-20 sm:!w-24`} onBlur={(e) => e.target.value !== max && go({ max: e.target.value || null })} />
            <select aria-label="商品排序" value={sort} onChange={(e) => go({ sort: e.target.value || null })} className={`${inputCls} !w-auto min-w-0 flex-1 sm:flex-none`}>
              <option value="">最新发布</option><option value="price_asc">价格从低到高</option><option value="price_desc">价格从高到低</option>
            </select>
          </div>
        </div>
      </section>

      {err && <p className="rounded-lg bg-rose-50 p-3 text-sm text-rose-700">{err}</p>}
      {!data && !err && (
        <div className="grid grid-cols-2 gap-3 sm:gap-5 md:grid-cols-3 lg:grid-cols-4">
          {Array.from({ length: 8 }, (_, i) => <Skeleton key={i} className="aspect-[4/5]" />)}
        </div>
      )}
      {data && data.content.length === 0 && <Empty title="没有找到商品" hint="换个关键词或放宽筛选条件试试" />}
      {data && data.content.length > 0 && (
        <>
          <p className="text-sm text-slate-500">共 {data.total} 件在售商品</p>
          <div className="grid grid-cols-2 gap-3 sm:gap-5 md:grid-cols-3 lg:grid-cols-4">
            {data.content.map((it) => <ItemCardView key={it.id} item={it} />)}
          </div>
          <Pager page={data.page} totalPages={data.totalPages} onPage={(p) => go({ page: String(p) })} />
        </>
      )}
    </div>
  );
}

export default function HomePage() {
  return <Suspense><Home /></Suspense>;
}
