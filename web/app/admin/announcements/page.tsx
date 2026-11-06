"use client";

import { useCallback, useEffect, useState } from "react";
import { api, when, type Announcement } from "@/lib/api";
import { Button, Card, Confirm, Empty, inputCls, Skeleton, useAction } from "@/components/ui";

export default function AnnouncementsPage() {
  const { busy, run } = useAction();
  const [rows, setRows] = useState<Announcement[] | null>(null);
  const [title, setTitle] = useState("");
  const [content, setContent] = useState("");
  const [del, setDel] = useState<Announcement | null>(null);

  const load = useCallback(() => api.get<Announcement[]>("/api/admin/announcements").then(setRows), []);
  useEffect(() => { load(); }, [load]);

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-bold text-slate-900">公告</h1>
      <Card>
        <form className="space-y-3" onSubmit={(e) => { e.preventDefault(); run(() => api.post("/api/admin/announcements", { title, content }), "公告已发布", () => { setTitle(""); setContent(""); load(); }); }}>
          <input className={inputCls} required maxLength={80} placeholder="公告标题" value={title} onChange={(e) => setTitle(e.target.value)} />
          <textarea className={inputCls} required maxLength={2000} rows={3} placeholder="公告内容" value={content} onChange={(e) => setContent(e.target.value)} />
          <div className="text-right"><Button type="submit" disabled={busy}>发布公告</Button></div>
        </form>
      </Card>
      {!rows && <Skeleton className="h-40" />}
      {rows && rows.length === 0 && <Empty title="还没有公告" />}
      {rows?.map((a) => (
        <Card key={a.id} className="flex flex-col gap-3 sm:flex-row sm:items-start">
          <div className="min-w-0 flex-1">
            <p className="font-medium text-slate-900">{a.title}</p>
            <p className="mt-1 whitespace-pre-wrap text-sm text-slate-600">{a.content}</p>
            <p className="mt-2 text-xs text-slate-400">{when(a.createdAt)}</p>
          </div>
          <Button size="sm" variant="secondary" className="self-end sm:self-auto" disabled={busy} onClick={() => setDel(a)}>删除</Button>
        </Card>
      ))}
      <Confirm open={!!del} danger title="确认删除公告？" body={del?.title} confirmText="删除" onCancel={() => setDel(null)}
        onConfirm={() => { const t = del!; setDel(null); run(() => api.del(`/api/admin/announcements/${t.id}`), "公告已删除", load); }} />
    </div>
  );
}
