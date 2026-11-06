"use client";

import Link from "next/link";
import { use, useCallback, useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { api, ApiError, img, money, when, type CommentItem, type ItemDetail, type Meetup, type Order } from "@/lib/api";
import { useSession } from "@/components/session";
import { Button, Card, Confirm, inputCls, Skeleton, StatusBadge, useAction } from "@/components/ui";

export default function ItemPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = use(params);
  const { me, toast } = useSession();
  const router = useRouter();
  const { busy, run } = useAction();
  const [item, setItem] = useState<ItemDetail | null>(null);
  const [notFound, setNotFound] = useState(false);
  const [comments, setComments] = useState<CommentItem[]>([]);
  const [points, setPoints] = useState<Meetup[]>([]);
  const [point, setPoint] = useState("");
  const [shot, setShot] = useState(0);
  const [ask, setAsk] = useState(false);
  const [text, setText] = useState("");
  const [replying, setReplying] = useState<{ id: number; text: string } | null>(null);

  const load = useCallback(async () => {
    try {
      setItem(await api.get<ItemDetail>(`/api/items/${id}`));
      setComments(await api.get<CommentItem[]>(`/api/items/${id}/comments`));
    } catch (e) {
      if (e instanceof ApiError && e.status === 404) setNotFound(true);
    }
  }, [id]);

  useEffect(() => { load(); }, [load, me?.id]);
  useEffect(() => { api.get<Meetup[]>("/api/meetup-points").then(setPoints).catch(() => {}); }, []);

  if (notFound) {
    return (
      <div className="py-24 text-center">
        <p className="text-lg font-medium text-slate-700">商品不存在或不可见</p>
        <Link href="/" className="mt-3 inline-block text-sm text-indigo-600">回到首页</Link>
      </div>
    );
  }
  if (!item) {
    return <div className="grid gap-8 md:grid-cols-2"><Skeleton className="aspect-[4/3]" /><div className="space-y-3"><Skeleton className="h-8 w-2/3" /><Skeleton className="h-6 w-1/4" /><Skeleton className="h-32" /></div></div>;
  }

  const gallery = item.images.map((n) => img(n)!).filter(Boolean);
  const canBuy = !item.owner && item.status.code === "ON_SALE";

  function needLogin() {
    toast("info", "请先登录");
    router.push("/login");
  }

  async function buy() {
    if (!me) return needLogin();
    if (!point) return toast("err", "请先选择校内面交点");
    setAsk(false);
    await run(() => api.post<Order>(`/api/items/${id}/orders`, { meetupPointId: Number(point) }),
      "下单成功，请在订单页完成付款", () => router.push("/my/orders"));
  }

  async function fav() {
    if (!me) return needLogin();
    await run(() => api.post<{ favorited: boolean }>(`/api/items/${id}/favorite`), undefined,
      (r) => { toast("ok", r.favorited ? "已收藏" : "已取消收藏"); load(); });
  }

  async function send() {
    if (!me) return needLogin();
    await run(() => api.post(`/api/items/${id}/comments`, { content: text }), "留言成功", () => { setText(""); load(); });
  }

  return (
    <div className="space-y-10">
      <div className="grid gap-8 md:grid-cols-2">
        <div>
          <div className="aspect-[4/3] overflow-hidden rounded-2xl bg-slate-100 ring-1 ring-slate-200/70">
            {gallery[shot] ? /* eslint-disable-next-line @next/next/no-img-element */ <img src={gallery[shot]} alt={item.title} className="h-full w-full object-cover" /> : null}
          </div>
          {gallery.length > 1 && (
            <div className="mt-3 flex gap-2">
              {gallery.map((g, i) => (
                // eslint-disable-next-line @next/next/no-img-element
                <button key={g} onClick={() => setShot(i)} className={`h-16 w-20 overflow-hidden rounded-lg ring-2 transition ${i === shot ? "ring-indigo-500" : "ring-transparent opacity-70 hover:opacity-100"}`}>
                  <img src={g} alt="" className="h-full w-full object-cover" />
                </button>
              ))}
            </div>
          )}
        </div>

        <div className="space-y-4">
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge kind="item" code={item.status.code} label={item.status.label} />
            <span className="rounded-full bg-slate-100 px-2 py-0.5 text-xs text-slate-600">{item.condition.label}</span>
            <span className="rounded-full bg-slate-100 px-2 py-0.5 text-xs text-slate-600">{item.category}</span>
          </div>
          <h1 className="text-2xl font-bold text-slate-900">{item.title}</h1>
          <p className="text-3xl font-bold text-rose-600">{money(item.price)}</p>
          <p className="whitespace-pre-wrap text-sm leading-relaxed text-slate-700">{item.description}</p>
          <p className="text-xs text-slate-500">卖家：{item.seller.nickname} · 发布于 {when(item.createdAt)}</p>
          {item.rejectReason && <p className="rounded-lg bg-rose-50 p-3 text-sm text-rose-700">审核驳回：{item.rejectReason}</p>}

          {canBuy && (
            <Card className="space-y-3 !bg-indigo-50/60 ring-indigo-100">
              <label className="block text-sm font-medium text-slate-700">选择校内面交点
                <select value={point} onChange={(e) => setPoint(e.target.value)} className={`${inputCls} mt-1`} aria-label="面交点">
                  <option value="">请选择…</option>
                  {points.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
                </select>
              </label>
              <p className="text-xs text-slate-500">付款后货款先进入担保账户，当面交接并核销后才会放给卖家。</p>
              <div className="flex gap-2">
                <Button size="lg" className="flex-1" disabled={busy} onClick={() => (me ? (point ? setAsk(true) : toast("err", "请先选择校内面交点")) : needLogin())}>立即购买</Button>
                <Button size="lg" variant="secondary" disabled={busy} onClick={fav}>{item.favorited ? "★ 已收藏" : "☆ 收藏"}</Button>
              </div>
            </Card>
          )}
          {!canBuy && !item.owner && (
            <div className="flex items-center gap-2">
              <Button size="lg" variant="secondary" disabled>{item.status.code === "SOLD" ? "已售出" : "交易中"}</Button>
              <Button size="lg" variant="secondary" disabled={busy} onClick={fav}>{item.favorited ? "★ 已收藏" : "☆ 收藏"}</Button>
            </div>
          )}
          {item.owner && <Link href={`/items/${item.id}/edit`} className="inline-block rounded-lg px-4 py-2 text-sm font-medium text-indigo-700 ring-1 ring-indigo-200 hover:bg-indigo-50">编辑我的商品</Link>}
        </div>
      </div>

      <section>
        <h2 className="mb-4 text-lg font-semibold text-slate-900">留言（{comments.length}）</h2>
        <div className="space-y-3">
          {comments.map((c) => (
            <Card key={c.id} className="!p-4">
              <div className="flex items-baseline justify-between"><span className="text-sm font-medium text-slate-800">{c.author.nickname}</span><span className="text-xs text-slate-400">{when(c.createdAt)}</span></div>
              <p className="mt-1 text-sm text-slate-700">{c.content}</p>
              {c.reply && <p className="mt-2 rounded-lg bg-indigo-50 p-2.5 text-sm text-indigo-900"><b>卖家回复：</b>{c.reply}</p>}
              {item.owner && !c.reply && (
                replying?.id === c.id ? (
                  <div className="mt-2 flex gap-2">
                    <input className={inputCls} value={replying.text} onChange={(e) => setReplying({ id: c.id, text: e.target.value })} placeholder="回复内容" />
                    <Button size="sm" disabled={busy} onClick={() => run(() => api.post(`/api/comments/${c.id}/reply`, { content: replying.text }), "回复成功", () => { setReplying(null); load(); })}>发送</Button>
                  </div>
                ) : <button className="mt-2 text-xs text-indigo-600" onClick={() => setReplying({ id: c.id, text: "" })}>回复</button>
              )}
            </Card>
          ))}
          {comments.length === 0 && <p className="text-sm text-slate-500">还没有留言，问问卖家吧。</p>}
        </div>
        {["ON_SALE", "LOCKED", "SOLD"].includes(item.status.code) && (
          <div className="mt-4 flex gap-2">
            <input className={inputCls} value={text} maxLength={500} onChange={(e) => setText(e.target.value)} placeholder={me ? "写下你的问题…" : "登录后留言"} disabled={!me} />
            <Button disabled={busy || !text.trim()} onClick={send}>留言</Button>
          </div>
        )}
      </section>

      <Confirm open={ask} title="确认下单？" body={`将以 ${money(item.price)} 下单，面交点：${points.find((p) => String(p.id) === point)?.name ?? ""}。`} confirmText="确认下单" onCancel={() => setAsk(false)} onConfirm={buy} />
    </div>
  );
}
