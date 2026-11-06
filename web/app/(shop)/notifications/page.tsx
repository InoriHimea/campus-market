"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { api, when, type NotificationPageData, type NotificationRow } from "@/lib/api";
import { RequireLogin } from "@/components/RequireLogin";
import { useSession } from "@/components/session";
import { Badge, Button, Card, Empty, Pager, Skeleton } from "@/components/ui";

function List() {
  const { toast } = useSession();
  const [data, setData] = useState<NotificationPageData | null>(null);
  const [page, setPage] = useState(0);
  const [busy, setBusy] = useState(false);

  const load = useCallback((p: number) => api.get<NotificationPageData>(`/api/notifications?page=${p}`).then(setData), []);
  useEffect(() => { load(page); }, [load, page]);

  async function read(id: number) {
    await api.post(`/api/notifications/${id}/read`);
    load(page);
  }

  async function readAll() {
    setBusy(true);
    try {
      const n = await api.post<number>("/api/notifications/read-all");
      toast("info", n > 0 ? `已标记 ${n} 条为已读` : "没有未读通知");
      load(page);
    } finally { setBusy(false); }
  }

  if (!data) return <Skeleton className="h-64" />;
  if (data.page.content.length === 0) {
    return <Empty title="还没有通知" hint="卖家资格审核结果、商品审核结果会出现在这里" />;
  }

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <p className="text-sm text-slate-500">{data.unread > 0 ? `${data.unread} 条未读` : "全部已读"}</p>
        <Button variant="secondary" size="sm" disabled={busy || data.unread === 0} onClick={readAll}>全部标记已读</Button>
      </div>
      <div className="space-y-3">
        {data.page.content.map((n) => <Row key={n.id} n={n} onRead={() => read(n.id)} />)}
      </div>
      <Pager page={data.page.page} totalPages={data.page.totalPages} onPage={setPage} />
    </div>
  );
}

function Row({ n, onRead }: { n: NotificationRow; onRead: () => void }) {
  return (
    <Card className={n.read ? "!bg-slate-50/60" : ""}>
      <div className="flex flex-wrap items-center gap-2">
        <Badge tone={n.read ? "slate" : "indigo"}>{n.typeLabel}</Badge>
        <span className="font-medium text-slate-900">{n.title}</span>
        {!n.read && <span className="h-2 w-2 rounded-full bg-indigo-500" aria-label="未读" />}
        <span className="ml-auto text-xs text-slate-400">{when(n.createdAt)}</span>
      </div>
      <p className="mt-1 text-sm text-slate-600">{n.body}</p>
      <div className="mt-2 flex gap-3 text-xs">
        {n.link && <Link href={n.link} className="font-medium text-indigo-600 hover:text-indigo-500">去查看 →</Link>}
        {!n.read && <button className="text-slate-500 hover:text-slate-700" onClick={onRead}>标记已读</button>}
      </div>
    </Card>
  );
}

export default function NotificationsPage() {
  return (
    <RequireLogin>
      <div className="mx-auto max-w-2xl">
        <h1 className="mb-6 text-2xl font-bold text-slate-900">通知</h1>
        <List />
      </div>
    </RequireLogin>
  );
}
