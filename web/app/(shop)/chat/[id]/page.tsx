"use client";

import Link from "next/link";
import { use, useEffect, useRef, useState } from "react";
import { api, ApiError, money, when, type ChatMessage, type Conversation, type MessagePage, type ModerationHit } from "@/lib/api";
import { RequireLogin } from "@/components/RequireLogin";
import { useSession } from "@/components/session";
import { Badge, Button, Card, inputCls, Skeleton } from "@/components/ui";
import { ModerationEvidence } from "@/components/ModerationEvidence";

export default function ChatPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = use(params);
  const { me } = useSession();
  const [conversation, setConversation] = useState<Conversation | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [text, setText] = useState("");
  const [image, setImage] = useState<File | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [hits, setHits] = useState<ModerationHit[]>([]);
  const [retry, setRetry] = useState(0);
  const cursor = useRef(0);
  const records = useRef(new Map<number, ChatMessage>());
  const fileInput = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (!me) return;
    let active = true;
    let timer: number;
    cursor.current = 0;
    records.current = new Map();
    setMessages([]); setConversation(null);
    async function poll() {
      try {
        const c = await api.get<Conversation>(`/api/conversations/${id}`);
        if (!active) return;
        setConversation(c);
        let more = true;
        while (more && active) {
          const since = cursor.current;
          const page = await api.get<MessagePage>(`/api/conversations/${id}/messages?since=${since}&limit=50`);
          if (!active) return;
          page.content.forEach((m) => records.current.set(m.id, m));
          cursor.current = Math.max(cursor.current, page.nextSince);
          more = page.hasMore && page.nextSince > since;
        }
        // Only two things change behind the cursor: report hiding, and the outcome of my own pending messages.
        // Approvals append new IDs, which the forward scan above already returned.
        // The API accepts at most 100 IDs per call: cover every pending ID each poll so none can starve.
        const watch = [...records.current.values()].filter((m) => m.senderId === me?.id && m.moderationStatus === "PENDING").map((m) => m.id);
        let offset = 0;
        do {
          const batch = watch.slice(offset, offset + 100);
          const changed = await api.get<ChatMessage[]>(`/api/conversations/${id}/messages/updates?through=${cursor.current}${batch.map((w) => `&watch=${w}`).join("")}`);
          if (!active) return;
          changed.forEach((m) => records.current.set(m.id, m));
          offset += 100;
        } while (offset < watch.length);
        setMessages([...records.current.values()].sort((a, b) => a.id - b.id));
        await api.post(`/api/conversations/${id}/read`, { throughId: cursor.current });
        if (active) { setError(""); window.dispatchEvent(new Event("chat-read")); }
      } catch (e) { if (active) setError(e instanceof ApiError ? e.message : "无法连接服务器"); }
      finally { if (active) timer = window.setTimeout(poll, 5000); }
    }
    poll();
    return () => { active = false; window.clearTimeout(timer); };
  }, [id, me?.id, retry]);

  async function send(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy || (!image && !text.trim())) return;
    setBusy(true); setError(""); setHits([]);
    try {
      let message: ChatMessage;
      if (image) {
        const form = new FormData(); form.append("image", image);
        message = await api.post<ChatMessage>(`/api/conversations/${id}/images`, form);
        setImage(null); if (fileInput.current) fileInput.current.value = "";
      } else {
        message = await api.post<ChatMessage>(`/api/conversations/${id}/messages`, { content: text.trim() });
        setText("");
      }
      records.current.set(message.id, message);
      setMessages([...records.current.values()].sort((a, b) => a.id - b.id));
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "发送失败，请重试");
      if (e instanceof ApiError) setHits(e.hits);
    } finally { setBusy(false); }
  }

  return <RequireLogin><div className="mx-auto max-w-3xl space-y-4">
    <div className="flex flex-wrap items-center justify-between gap-2"><h1 className="text-xl font-bold">{conversation ? `与 ${conversation.counterpart} 的私信` : "商品私信"}</h1><Link href="/messages" className="text-sm text-indigo-700">所有会话</Link></div>
    {conversation && <Link href={`/users/${me?.id === conversation.buyerId ? conversation.sellerId : conversation.buyerId}`} className="inline-block text-sm text-indigo-700">对方信用与公开评价</Link>}
    {conversation && <Card className="sticky top-16 z-10 flex min-w-0 items-center gap-3"><Link href={`/items/${conversation.itemId}`} className="flex min-w-0 flex-1 items-center gap-3">
      {conversation.itemCover && <img src={conversation.itemCover} alt="会话商品" className="h-14 w-14 shrink-0 rounded-lg object-cover" />}
      <div className="min-w-0"><p className="break-words font-semibold">{conversation.itemTitle}</p><p className="text-sm text-rose-600">{money(conversation.itemPrice)} {conversation.negotiable && "· 可议价"}</p></div>
    </Link></Card>}
    {error && <div role="alert" className="space-y-2 text-sm text-rose-700"><p>{error}</p><Button variant="secondary" onClick={() => setRetry((v) => v + 1)}>重新连接</Button></div>}
    {!conversation && !error && <Skeleton className="h-32" />}
    <section aria-label="聊天记录" className="space-y-3">
      {conversation && messages.length === 0 && <p className="py-8 text-center text-sm text-slate-500">还没有消息，请友善沟通，勿发送个人敏感信息。</p>}
      {messages.filter((m) => m.moderationStatus !== "SUPERSEDED").map((m) => <article key={m.id} data-message-id={m.id} className={`max-w-full rounded-xl p-3 text-sm ${m.kind === "SYSTEM" ? "bg-slate-100 text-center text-slate-600" : m.senderId === me?.id ? "ml-auto w-fit bg-indigo-50" : "mr-auto w-fit bg-white ring-1 ring-slate-200"}`}>
        <p className="mb-1 text-xs text-slate-500">{m.kind === "SYSTEM" ? "系统消息" : m.senderId === me?.id ? "我" : conversation?.counterpart} · {when(m.createdAt)}</p>
        {m.moderationStatus === "HIDDEN" ? <p className="text-slate-500">消息因举报处理已隐藏</p> : <>
          {m.content && <p className="whitespace-pre-wrap break-words [overflow-wrap:anywhere]">{m.content}</p>}
          {m.kind === "IMAGE" && (m.imageUrl ? <a href={m.imageUrl} target="_blank" rel="noreferrer"><img src={m.imageUrl} alt="私信图片" className="max-h-72 max-w-full rounded-lg" /></a> : <p>图片暂不可见</p>)}
          {m.moderationStatus === "PENDING" && <Badge tone="amber">待人工审核，仅自己可见</Badge>}
          {m.moderationStatus === "REJECTED" && <Badge tone="rose">审核未通过，仅自己可见</Badge>}
          {m.moderationStatus === "APPROVED" && m.kind !== "SYSTEM" && m.senderId !== me?.id && me?.role === "USER" && <Link href={`/reports/new?targetType=MESSAGE&targetId=${m.id}`} className="mt-2 block text-xs text-rose-700">举报此消息</Link>}
        </>}
      </article>)}
    </section>
    <ModerationEvidence hits={hits} />
    {conversation && <form onSubmit={send} className="space-y-3 rounded-xl bg-white p-4 ring-1 ring-slate-200">
      <label className="block text-sm font-medium">私信内容<textarea aria-label="私信内容" className={`${inputCls} mt-1`} rows={3} maxLength={2000} value={text} onChange={(e) => setText(e.target.value)} disabled={busy || !!image} /></label>
      <label className="block text-sm">发送图片（须人工审核）<input ref={fileInput} aria-label="私信图片" type="file" accept="image/jpeg,image/png,image/webp,image/gif" className="mt-1 block w-full min-w-0 text-sm" disabled={busy} onChange={(e) => setImage(e.target.files?.[0] ?? null)} /></label>
      {image && <p className="break-words text-xs text-slate-500">将发送图片：{image.name}，文本请另行发送。</p>}
      <Button type="submit" disabled={busy || (!image && !text.trim())}>{busy ? "发送中…" : image ? "发送图片" : "发送消息"}</Button>
    </form>}
  </div></RequireLogin>;
}
