"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api, ApiError, money, when, type Conversation } from "@/lib/api";
import { RequireLogin } from "@/components/RequireLogin";
import { Badge, Button, Card, Empty, Skeleton } from "@/components/ui";

function Messages() {
  const [rows, setRows] = useState<Conversation[] | null>(null);
  const [error, setError] = useState("");
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    let active = true;
    let timer: number;
    async function poll() {
      try {
        const data = await api.get<Conversation[]>("/api/conversations");
        if (active) { setRows(data); setError(""); }
      } catch (e) { if (active) setError(e instanceof ApiError ? e.message : "无法连接服务器"); }
      finally { if (active) timer = window.setTimeout(poll, 5000); }
    }
    poll();
    return () => { active = false; window.clearTimeout(timer); };
  }, [retry]);
  return <div className="space-y-4">
    <h1 className="text-2xl font-bold">私信</h1>
    {error && <div role="alert" className="space-y-2 text-sm text-rose-700"><p>{error}</p><Button variant="secondary" onClick={() => setRetry((v) => v + 1)}>重试</Button></div>}
    {!rows && !error && <Skeleton className="h-40" />}
    {rows?.length === 0 && <Empty title="暂无会话" hint="在商品详情点击联系卖家，开始私下沟通。" action={{ href: "/", text: "去逛逛" }} />}
    {rows?.map((c) => <Link key={c.id} href={`/chat/${c.id}`} className="block focus-visible:outline-indigo-600"><Card className="flex min-w-0 items-center gap-3">
      {c.itemCover && <img src={c.itemCover} alt="" className="h-16 w-16 shrink-0 rounded-lg object-cover" />}
      <div className="min-w-0 flex-1"><p className="break-words font-semibold">{c.counterpart}</p><p className="truncate text-sm text-slate-600">{c.itemTitle} · {money(c.itemPrice)}</p><p className="text-xs text-slate-500">{when(c.lastMessageAt)}</p></div>
      {c.unread > 0 && <Badge tone="rose">{c.unread} 未读</Badge>}
    </Card></Link>)}
  </div>;
}
export default function MessagesPage() { return <RequireLogin><Messages /></RequireLogin>; }
