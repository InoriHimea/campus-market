"use client";

import { useCallback, useEffect, useState } from "react";
import { api, type Meetup } from "@/lib/api";
import { Badge, Button, Card, Confirm, inputCls, Skeleton, useAction } from "@/components/ui";

export default function MeetupsPage() {
  const { busy, run } = useAction();
  const [rows, setRows] = useState<Meetup[] | null>(null);
  const [name, setName] = useState("");
  const [sort, setSort] = useState("0");
  const [off, setOff] = useState<Meetup | null>(null);

  const load = useCallback(() => api.get<Meetup[]>("/api/admin/meetup-points").then(setRows), []);
  useEffect(() => { load(); }, [load]);

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-bold text-slate-900">面交点</h1>
      <p className="rounded-xl bg-indigo-50 px-4 py-2.5 text-xs text-indigo-800">下单必须选择一个<b>启用中</b>的校内面交点。面交点只停用、不删除：历史订单保存了下单时的地点名称，不受影响。迁移自带的是通用示例地点，上线前请改成本校实际的公共场所。</p>
      <Card>
        <form className="flex flex-col gap-2 sm:flex-row sm:flex-wrap" onSubmit={(e) => { e.preventDefault(); run(() => api.post("/api/admin/meetup-points", { name, sortOrder: Number(sort) || 0 }), "面交点已添加", () => { setName(""); load(); }); }}>
          <input className={`${inputCls} sm:!w-72`} required maxLength={40} placeholder="新面交点名称，如：图书馆东门" value={name} onChange={(e) => setName(e.target.value)} />
          <input className={`${inputCls} sm:!w-28`} type="number" placeholder="排序号" value={sort} onChange={(e) => setSort(e.target.value)} />
          <Button type="submit" disabled={busy}>添加面交点</Button>
        </form>
      </Card>
      {!rows && <Skeleton className="h-40" />}
      {rows && (
        <Card className="!p-0">
          <ul className="divide-y divide-slate-100">
            {rows.map((p) => (
              <li key={p.id} className="flex flex-wrap items-center gap-x-4 gap-y-2 px-4 py-3 sm:px-5">
                <span className="w-6 text-sm text-slate-400 sm:w-8">{p.id}</span>
                <span className="min-w-0 flex-1 break-words font-medium text-slate-900">{p.name}</span>
                <span className="text-xs text-slate-400">排序 {p.sortOrder}</span>
                {p.enabled ? <Badge tone="emerald">启用中</Badge> : <Badge>已停用</Badge>}
                {p.enabled
                  ? <Button size="sm" variant="secondary" disabled={busy} onClick={() => setOff(p)}>停用</Button>
                  : <Button size="sm" variant="secondary" disabled={busy} onClick={() => run(() => api.post(`/api/admin/meetup-points/${p.id}/enable`), "面交点已启用", load)}>启用</Button>}
              </li>
            ))}
          </ul>
        </Card>
      )}
      <Confirm open={!!off} danger title="确认停用？" body="停用后买家下单时不能再选择该面交点。" confirmText="停用" onCancel={() => setOff(null)}
        onConfirm={() => { const t = off!; setOff(null); run(() => api.post(`/api/admin/meetup-points/${t.id}/disable`), "面交点已停用", load); }} />
    </div>
  );
}
