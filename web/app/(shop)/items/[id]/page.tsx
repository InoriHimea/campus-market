"use client";

import Link from "next/link";
import { use, useCallback, useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { api, ApiError, img, money, when, type CommentItem, type ItemDetail, type Meetup, type Order, type ModerationHit, type Conversation } from "@/lib/api";
import { useSession } from "@/components/session";
import { Button, Card, Confirm, inputCls, Skeleton, StatusBadge, useAction } from "@/components/ui";
import { ModerationEvidence } from "@/components/ModerationEvidence";
import { OfferList } from "@/components/OfferList";
import { useItemExposure } from "@/components/useItemExposure";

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
  const viewer = useRef<HTMLDialogElement>(null);
  const [zoomed, setZoomed] = useState(false);
  const [ask, setAsk] = useState(false);
  const [text, setText] = useState("");
  const [replying, setReplying] = useState<{ id: number; text: string } | null>(null);
  const [hits, setHits] = useState<ModerationHit[]>([]);
  const [offerAmount, setOfferAmount] = useState("");
  const [offerRefresh, setOfferRefresh] = useState(0);
  const exposure = useItemExposure<HTMLDivElement>("item.detail", item?.id === Number(id) && item.status.code === "ON_SALE" ? item.id : null);

  const load = useCallback(async () => {
    try {
      setItem(await api.get<ItemDetail>(`/api/items/${id}`));
      setComments(await api.get<CommentItem[]>(`/api/items/${id}/comments`));
    } catch (e) {
      if (e instanceof ApiError && e.status === 404) setNotFound(true);
    }
  }, [id]);

  useEffect(() => { setComments([]); load(); }, [load, me?.id]);
  useEffect(() => { api.get<Meetup[]>("/api/meetup-points").then(setPoints).catch(() => {}); }, []);

  if (notFound) {
    return (
      <div className="py-24 text-center">
        <p className="text-lg font-medium text-slate-700">商品不存在或不可见</p>
        <Link href="/" className="mt-3 inline-block text-sm text-[var(--brand)]">回到首页</Link>
      </div>
    );
  }
  if (!item) {
    return <div className="grid items-start gap-6 md:grid-cols-2 lg:gap-10"><Skeleton className="aspect-[4/3]" /><div className="space-y-3"><Skeleton className="h-8 w-2/3" /><Skeleton className="h-6 w-1/4" /><Skeleton className="h-32" /></div></div>;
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

  async function send(reply?: { id: number; text: string }) {
    if (!me) return needLogin();
    setHits([]);
    await run(async () => {
      try {
        return await api.post<CommentItem>(reply ? `/api/comments/${reply.id}/reply` : `/api/items/${id}/comments`, { content: reply ? reply.text : text });
      } catch (e) {
        if (e instanceof ApiError) setHits(e.hits);
        throw e;
      }
    }, undefined, (result) => {
      const status = reply ? result.replyModerationStatus : result.moderationStatus;
      toast("ok", status === "PENDING" ? "已提交人工审核，通过前不会公开显示" : reply ? "回复已发布" : "留言已发布");
      if (reply) setReplying(null); else setText("");
      load();
    });
  }

  return (
    <div ref={exposure} className="space-y-8">
      <nav aria-label="面包屑" className="flex min-w-0 items-center gap-2 text-xs text-slate-500"><Link href="/" className="shrink-0 hover:text-[var(--brand)]">校园集市</Link><span>/</span><span className="truncate">{item.category}</span></nav>
      <div className="grid items-start gap-6 md:grid-cols-2 lg:gap-10">
        <div className="min-w-0">
          <button type="button" aria-label="放大商品图片" disabled={!gallery[shot]} onClick={() => { setZoomed(false); viewer.current?.showModal(); }} className="relative block aspect-square w-full overflow-hidden rounded-xl border border-slate-200 bg-white text-slate-500 focus-visible:outline-2 focus-visible:outline-[var(--brand)]">
            {gallery[shot] ? /* eslint-disable-next-line @next/next/no-img-element */ <img src={gallery[shot]} alt={item.title} className="h-full w-full object-contain" /> : <span className="text-sm">暂无商品图片</span>}
            {gallery[shot] && <span className="absolute bottom-3 right-3 rounded-md bg-white/95 px-3 py-1.5 text-xs text-slate-700">查看大图 · {shot + 1}/{gallery.length}</span>}
          </button>
          {gallery.length > 1 && (
            <div aria-label="商品图片" className="mt-3 flex gap-2 overflow-x-auto p-1">
              {gallery.map((g, i) => (
                <button key={`${g}-${i}`} aria-label={`查看第 ${i + 1} 张图片`} aria-pressed={i === shot} onClick={() => setShot(i)} className={`h-16 w-16 shrink-0 overflow-hidden rounded-lg ring-2 transition ${i === shot ? "ring-[var(--brand)]" : "ring-transparent opacity-70 hover:opacity-100"}`}>
                  {/* eslint-disable-next-line @next/next/no-img-element */}
                  <img src={g} alt="" className="h-full w-full object-cover" />
                </button>
              ))}
            </div>
          )}
          <p className="mt-4 text-xs leading-6 text-slate-500">以实物为准，建议面交时核对商品状态与配件。</p>
          <dialog ref={viewer} aria-label="商品图片查看器" className="fixed inset-0 m-auto h-[90dvh] max-h-none w-[96vw] max-w-5xl overflow-hidden rounded-xl border border-slate-200 bg-white p-0 backdrop:bg-slate-950/70" onClose={() => setZoomed(false)} onKeyDown={(e) => {
            if (e.key === "ArrowLeft") { e.preventDefault(); setShot((v) => (v - 1 + gallery.length) % gallery.length); setZoomed(false); }
            if (e.key === "ArrowRight") { e.preventDefault(); setShot((v) => (v + 1) % gallery.length); setZoomed(false); }
          }}>
            <div className="flex h-full flex-col">
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-200 p-3"><p className="text-sm font-medium">商品图片 {shot + 1} / {gallery.length}</p><div className="flex gap-2"><Button variant="secondary" size="sm" onClick={() => setZoomed((v) => !v)}>{zoomed ? "适应窗口" : "放大图片"}</Button><Button variant="secondary" size="sm" onClick={() => viewer.current?.close()}>关闭</Button></div></div>
              <div className="min-h-0 flex-1 overflow-auto bg-slate-50 p-2">
                {/* eslint-disable-next-line @next/next/no-img-element */}
                {gallery[shot] && <img src={gallery[shot]} alt={`${item.title}，第 ${shot + 1} 张`} className={zoomed ? "h-auto w-[180%] max-w-none" : "h-full w-full object-contain"} />}
              </div>
              {gallery.length > 1 && <div className="flex justify-between border-t border-slate-200 p-3"><Button variant="secondary" onClick={() => { setShot((v) => (v - 1 + gallery.length) % gallery.length); setZoomed(false); }}>上一张</Button><Button variant="secondary" onClick={() => { setShot((v) => (v + 1) % gallery.length); setZoomed(false); }}>下一张</Button></div>}
            </div>
          </dialog>
        </div>

        <div className="min-w-0 space-y-4">
          <div className="flex flex-wrap items-center gap-2">
            <StatusBadge kind="item" code={item.status.code} label={item.status.label} />
            <span className="rounded-full bg-slate-100 px-2 py-0.5 text-xs text-slate-600">{item.condition.label}</span>
            <span className="rounded-full bg-slate-100 px-2 py-0.5 text-xs text-slate-600">{item.category}</span>
          </div>
          <h1 className="break-words text-2xl font-bold text-slate-900">{item.title}</h1>
          <div className="flex flex-wrap items-baseline gap-3">
            <p className="text-4xl font-bold tracking-tight text-orange-700">{money(item.price)}</p>
            {item.originPrice != null && item.originPrice !== item.price && <span className="text-sm text-slate-400">原价 <del>{money(item.originPrice)}</del></span>}
            {item.negotiable && <span className="rounded-full bg-[var(--brand-soft)] px-2 py-0.5 text-xs text-[var(--brand)]">可议价</span>}
          </div>
          <p className="whitespace-pre-wrap text-sm leading-relaxed text-slate-700">{item.description}</p>
          <p className="text-xs text-slate-500">卖家：<Link href={`/users/${item.seller.id}`} className="text-[var(--brand)]">{item.seller.nickname} · 信用与评价</Link> · 发布于 {when(item.createdAt)}</p>
          {me?.role === "USER" && !item.owner && <Link href={`/reports/new?targetType=ITEM&targetId=${item.id}`} className="inline-block text-sm text-rose-700">举报商品</Link>}
          {item.expireAt && <p className="text-xs text-slate-500">到期时间：{when(item.expireAt)}</p>}
          {item.refreshedAt && <p className="text-xs text-slate-500">最近刷新：{when(item.refreshedAt)}（不延长有效期）</p>}
          {item.offShelfReason === "EXPIRED" && <p className="rounded-lg bg-amber-50 p-3 text-sm text-amber-800">商品已到期自动下架{item.owner ? "，可到“我的发布”重新提交审核。" : "。"}</p>}
          {item.rejectReason && <p className="rounded-lg bg-rose-50 p-3 text-sm text-rose-700">审核驳回：{item.rejectReason}</p>}
          {!item.owner && <Button variant="secondary" disabled={busy} onClick={() => {
            if (!me) return needLogin();
            run(() => api.post<Conversation>("/api/conversations", { itemId: item.id }), undefined, (c) => router.push(`/chat/${c.id}`));
          }}>联系卖家</Button>}

          {canBuy && (
            <Card className="space-y-3 !bg-[var(--brand-soft)] !shadow-none !ring-0">
              <label className="block text-sm font-medium text-slate-700">选择校内面交点
                <select value={point} onChange={(e) => setPoint(e.target.value)} className={`${inputCls} mt-1`} aria-label="面交点">
                  <option value="">请选择…</option>
                  {points.filter((p) => p.enabled).map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
                </select>
              </label>
              <p className="text-xs text-slate-500">付款后货款先进入担保账户，当面交接并核销后才会放给卖家。</p>
              <div className="flex gap-2">
                <Button size="lg" className="flex-1" disabled={busy} onClick={() => (me ? (point ? setAsk(true) : toast("err", "请先选择校内面交点")) : needLogin())}>立即购买</Button>
                <Button size="lg" variant="secondary" disabled={busy} onClick={fav}>{item.favorited ? "已收藏" : "收藏"}</Button>
              </div>
              {item.negotiable && <form className="space-y-2 border-t border-emerald-900/10 pt-3" onSubmit={(e) => {
                e.preventDefault();
                if (!me) return needLogin();
                if (!point) return toast("err", "请先选择校内面交点");
                run(() => api.post(`/api/items/${id}/offers`, { amount: Number(offerAmount), meetupPointId: Number(point) }), "报价已发送，24 小时内有效", () => { setOfferAmount(""); setOfferRefresh((v) => v + 1); });
              }}>
                <label className="block text-sm font-medium">我的报价（元）<input aria-label="我的报价" className={`${inputCls} mt-1`} type="number" min="0.01" step="0.01" required value={offerAmount} onChange={(e) => setOfferAmount(e.target.value)} /></label>
                <p className="text-xs text-slate-500">沿用上方所选面交点。卖家接受后，以报价生成新的待付款订单。</p>
                <Button type="submit" variant="secondary" disabled={busy || !offerAmount || !point}>提交报价</Button>
              </form>}
            </Card>
          )}
          {!canBuy && !item.owner && (
            <div className="flex items-center gap-2">
              <Button size="lg" variant="secondary" disabled>{item.status.label}</Button>
              <Button size="lg" variant="secondary" disabled={busy} onClick={fav}>{item.favorited ? "已收藏" : "收藏"}</Button>
            </div>
          )}
          {item.owner && ["DRAFT", "PENDING", "ON_SALE", "REJECTED", "OFF_SHELF"].includes(item.status.code) && <Link href={`/items/${item.id}/edit`} className="inline-block rounded-lg px-4 py-2 text-sm font-medium text-[var(--brand)] ring-1 ring-emerald-900/20 hover:bg-[var(--brand-soft)]">编辑我的商品</Link>}
        </div>
      </div>

      {me && <section className="space-y-3"><h2 className="text-lg font-semibold">{item.owner ? "收到的报价" : "我的报价记录"}</h2><OfferList itemId={item.id} seller={item.owner} refresh={offerRefresh} /></section>}
      <section>
        <h2 className="mb-4 text-lg font-semibold text-slate-900">留言（{comments.length}）</h2>
        <div className="space-y-3">
          {comments.map((c) => (
            <Card key={c.id} className="!p-4">
              <div className="flex flex-wrap items-baseline justify-between gap-2"><span className="text-sm font-medium text-slate-800">{c.author.nickname}</span><span className="text-xs text-slate-400">{when(c.createdAt)}</span></div>
              <p className="mt-1 break-words text-sm text-slate-700">{c.content}</p>
              {c.moderationStatus === "PENDING" && <p className="mt-1 text-xs text-amber-700">留言待人工审核，仅自己可见</p>}
              {c.moderationStatus === "REJECTED" && <p className="mt-1 text-xs text-rose-700">留言审核未通过，仅自己可见</p>}
              {c.reply && <p className="mt-2 rounded-lg bg-[var(--brand-soft)] p-2.5 text-sm text-[var(--brand)]"><b>卖家回复：</b>{c.reply}</p>}
              {c.reply && c.replyModerationStatus === "PENDING" && <p className="mt-1 text-xs text-amber-700">回复待人工审核，仅卖家自己可见</p>}
              {c.reply && c.replyModerationStatus === "REJECTED" && <p className="mt-1 text-xs text-rose-700">回复审核未通过，仅卖家自己可见</p>}
              {item.owner && !c.reply && (
                replying?.id === c.id ? (
                  <div className="mt-2 flex flex-wrap gap-2 sm:flex-nowrap">
                    <input className={inputCls} value={replying.text} onChange={(e) => setReplying({ id: c.id, text: e.target.value })} placeholder="回复内容" />
                    <Button size="sm" disabled={busy} onClick={() => send(replying)}>发送</Button>
                  </div>
                ) : <button className="mt-2 text-xs text-[var(--brand)]" onClick={() => setReplying({ id: c.id, text: "" })}>回复</button>
              )}
            </Card>
          ))}
          {comments.length === 0 && <p className="text-sm text-slate-500">还没有留言，问问卖家吧。</p>}
        </div>
        <div className="mt-3"><ModerationEvidence hits={hits} /></div>
        {["ON_SALE", "LOCKED", "SOLD"].includes(item.status.code) && (
          <div className="mt-4 flex flex-wrap gap-2 sm:flex-nowrap">
            <input className={inputCls} value={text} maxLength={500} onChange={(e) => setText(e.target.value)} placeholder={me ? "写下你的问题…" : "登录后留言"} disabled={!me} />
            <Button disabled={busy || !text.trim()} onClick={() => send()}>留言</Button>
          </div>
        )}
      </section>

      <Confirm open={ask} title="确认下单？" body={`将以 ${money(item.price)} 下单，面交点：${points.find((p) => String(p.id) === point)?.name ?? ""}。`} confirmText="确认下单" onCancel={() => setAsk(false)} onConfirm={buy} />
    </div>
  );
}
