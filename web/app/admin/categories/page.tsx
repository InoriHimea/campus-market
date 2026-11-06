"use client";

import { useCallback, useEffect, useState } from "react";
import { api, type Category } from "@/lib/api";
import { Button, Card, Confirm, inputCls, Skeleton, useAction } from "@/components/ui";

export default function CategoriesPage() {
  const { busy, run } = useAction();
  const [rows, setRows] = useState<Category[] | null>(null);
  const [edits, setEdits] = useState<Record<number, { name: string; sortOrder: string }>>({});
  const [name, setName] = useState("");
  const [sort, setSort] = useState("0");
  const [del, setDel] = useState<Category | null>(null);

  const load = useCallback(() => api.get<Category[]>("/api/categories").then((r) => { setRows(r); setEdits({}); }), []);
  useEffect(() => { load(); }, [load]);

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-bold text-slate-900">分类管理</h1>
      <Card>
        <form className="flex flex-col gap-2 sm:flex-row sm:flex-wrap" onSubmit={(e) => { e.preventDefault(); run(() => api.post("/api/admin/categories", { name, sortOrder: Number(sort) || 0 }), "分类已添加", () => { setName(""); load(); }); }}>
          <input className={`${inputCls} sm:!w-64`} required maxLength={30} placeholder="新分类名称" value={name} onChange={(e) => setName(e.target.value)} />
          <input className={`${inputCls} sm:!w-28`} type="number" placeholder="排序号" value={sort} onChange={(e) => setSort(e.target.value)} />
          <Button type="submit" disabled={busy}>添加分类</Button>
        </form>
      </Card>
      {!rows && <Skeleton className="h-48" />}
      {rows && (
        <Card className="overflow-x-auto !p-0">
          <table className="w-full text-left text-sm" data-stack>
            <thead className="bg-slate-50 text-xs text-slate-500"><tr><th className="px-4 py-3 font-medium">ID</th><th className="px-4 py-3 font-medium">名称</th><th className="px-4 py-3 font-medium">排序</th><th /></tr></thead>
            <tbody className="divide-y divide-slate-100">
              {rows.map((c) => {
                const e = edits[c.id] ?? { name: c.name, sortOrder: String(c.sortOrder) };
                const dirty = e.name !== c.name || e.sortOrder !== String(c.sortOrder);
                return (
                  <tr key={c.id}>
                    <td className="px-4 py-2 text-slate-400" data-label="ID">{c.id}</td>
                    <td className="px-4 py-2" data-label="名称"><input className={`${inputCls} !w-56 max-sm:!w-full`} maxLength={30} value={e.name} onChange={(ev) => setEdits({ ...edits, [c.id]: { ...e, name: ev.target.value } })} /></td>
                    <td className="px-4 py-2" data-label="排序"><input className={`${inputCls} !w-24`} type="number" value={e.sortOrder} onChange={(ev) => setEdits({ ...edits, [c.id]: { ...e, sortOrder: ev.target.value } })} /></td>
                    <td className="space-x-2 px-4 py-2 text-right max-sm:justify-end" data-label="操作">
                      <Button size="sm" disabled={busy || !dirty} onClick={() => run(() => api.put(`/api/admin/categories/${c.id}`, { name: e.name, sortOrder: Number(e.sortOrder) || 0 }), "分类已修改", load)}>保存</Button>
                      <Button size="sm" variant="secondary" disabled={busy} onClick={() => setDel(c)}>删除</Button>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </Card>
      )}
      <Confirm open={!!del} danger title="确认删除分类？" body={del ? `「${del.name}」下如果仍有商品将无法删除。` : ""} confirmText="删除" onCancel={() => setDel(null)}
        onConfirm={() => { const t = del!; setDel(null); run(() => api.del(`/api/admin/categories/${t.id}`), "分类已删除", load); }} />
    </div>
  );
}
