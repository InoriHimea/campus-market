"use client";

import { Suspense, useEffect, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { api, type Announcement, type Category, type ItemCard, type Page } from "@/lib/api";
import { ItemCardView } from "@/components/ItemCardView";
import { Button, Card, Empty, inputCls, Pager, Skeleton } from "@/components/ui";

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
    <div className="space-y-6">
      <section className="relative overflow-hidden rounded-3xl bg-gradient-to-br from-indigo-600 via-violet-600 to-fuchsia-600 px-6 py-10 text-white shadow-lg sm:px-10">
        <div className="absolute -right-10 -top-10 h-48 w-48 rounded-full bg-white/10 blur-2xl" />
        <h1 className="relative text-2xl font-bold sm:text-3xl">毕业季，让闲置在校园里流转</h1>
        <p className="relative mt-2 max-w-xl text-sm text-indigo-100">选好面交点，当面验货，付款先进担保账户；核销码确认交接后，货款才放给卖家。</p>
        <form className="relative mt-6 flex max-w-xl gap-2" onSubmit={(e) => { e.preventDefault(); go({ q: q.trim() || null }); }}>
          <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="搜索教材、数码、生活用品…"
            className="block w-full rounded-xl border-0 bg-white/95 px-4 py-2.5 text-sm text-slate-900 placeholder:text-slate-400 focus:ring-2 focus:ring-white" />
          <Button type="submit" className="!bg-slate-900 hover:!bg-slate-800">搜索</Button>
        </form>
      </section>

      {notes.length > 0 && (
        <div className="grid gap-3 sm:grid-cols-2">
          {notes.slice(0, 2).map((n) => (
            <Card key={n.id} className="!p-4">
              <p className="text-sm font-medium text-slate-900">📢 {n.title}</p>
              <p className="mt-1 line-clamp-2 text-xs text-slate-500">{n.content}</p>
            </Card>
          ))}
        </div>
      )}

      <div className="flex flex-wrap items-center gap-2">
        <button onClick={() => go({ category: null })}
          className={`rounded-full px-3.5 py-1.5 text-sm transition ${!category ? "bg-slate-900 text-white" : "bg-white text-slate-600 ring-1 ring-slate-200 hover:bg-slate-50"}`}>全部</button>
        {cats.map((c) => (
          <button key={c.id} onClick={() => go({ category: String(c.id) })}
            className={`rounded-full px-3.5 py-1.5 text-sm transition ${category === String(c.id) ? "bg-slate-900 text-white" : "bg-white text-slate-600 ring-1 ring-slate-200 hover:bg-slate-50"}`}>{c.name}</button>
        ))}
        <div className="ml-auto flex items-center gap-2 text-sm">
          <input defaultValue={min} placeholder="最低价" inputMode="decimal" className={`${inputCls} !w-24`}
            onBlur={(e) => e.target.value !== min && go({ min: e.target.value || null })} />
          <span className="text-slate-400">–</span>
          <input defaultValue={max} placeholder="最高价" inputMode="decimal" className={`${inputCls} !w-24`}
            onBlur={(e) => e.target.value !== max && go({ max: e.target.value || null })} />
          <select value={sort} onChange={(e) => go({ sort: e.target.value || null })} className={`${inputCls} !w-auto`}>
            <option value="">最新发布</option>
            <option value="price_asc">价格从低到高</option>
            <option value="price_desc">价格从高到低</option>
          </select>
        </div>
      </div>

      {err && <p className="rounded-lg bg-rose-50 p-3 text-sm text-rose-700">{err}</p>}
      {!data && !err && (
        <div className="grid grid-cols-2 gap-4 md:grid-cols-3 lg:grid-cols-4">
          {Array.from({ length: 8 }, (_, i) => <Skeleton key={i} className="aspect-[4/5]" />)}
        </div>
      )}
      {data && data.content.length === 0 && <Empty title="没有找到商品" hint="换个关键词或放宽筛选条件试试" />}
      {data && data.content.length > 0 && (
        <>
          <p className="text-sm text-slate-500">共 {data.total} 件在售商品</p>
          <div className="grid grid-cols-2 gap-4 md:grid-cols-3 lg:grid-cols-4">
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
