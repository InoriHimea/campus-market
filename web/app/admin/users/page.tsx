"use client";

import { useCallback, useEffect, useState } from "react";
import { api, when, type UserRow } from "@/lib/api";
import { Badge, Button, Card, Confirm, Skeleton, useAction } from "@/components/ui";

export default function UsersPage() {
  const { busy, run } = useAction();
  const [rows, setRows] = useState<UserRow[] | null>(null);
  const [target, setTarget] = useState<UserRow | null>(null);

  const load = useCallback(() => api.get<UserRow[]>("/api/admin/users").then(setRows), []);
  useEffect(() => { load(); }, [load]);

  return (
    <div className="space-y-4">
      <h1 className="text-xl font-bold text-slate-900">用户管理</h1>
      {!rows && <Skeleton className="h-64" />}
      {rows && (
        <Card className="overflow-x-auto !p-0">
          <table className="w-full text-left text-sm" data-stack>
            <thead className="bg-slate-50 text-xs text-slate-500">
              <tr>{["ID", "用户名", "昵称", "联系方式", "角色", "状态", "注册时间", ""].map((h) => <th key={h} className="px-4 py-3 font-medium">{h}</th>)}</tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {rows.map((u) => (
                <tr key={u.id} className="hover:bg-slate-50/60">
                  <td className="px-4 py-3 text-slate-400" data-label="ID">{u.id}</td>
                  <td className="px-4 py-3 font-medium text-slate-900" data-label="用户名">{u.username}</td>
                  <td className="px-4 py-3" data-label="昵称">{u.nickname}</td>
                  <td className="px-4 py-3 text-slate-500" data-label="联系方式">{u.contact ?? "—"}</td>
                  <td className="px-4 py-3" data-label="角色">{u.role === "ADMIN" ? <Badge tone="indigo">管理员</Badge> : "用户"}</td>
                  <td className="px-4 py-3" data-label="状态">{u.enabled ? <Badge tone="emerald">正常</Badge> : <Badge tone="rose">已禁用</Badge>}</td>
                  <td className="px-4 py-3 text-slate-500" data-label="注册时间">{when(u.createdAt)}</td>
                  <td className="px-4 py-3 text-right" data-label="操作">
                    {u.role !== "ADMIN" && (u.enabled
                      ? <Button size="sm" variant="secondary" disabled={busy} onClick={() => setTarget(u)}>禁用</Button>
                      : <Button size="sm" variant="secondary" disabled={busy} onClick={() => run(() => api.post(`/api/admin/users/${u.id}/enable`), "账号已启用", load)}>启用</Button>)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}
      <Confirm open={!!target} danger title="确认禁用该账号？" body={target ? `${target.username} 将立即被踢下线且无法登录。` : ""} confirmText="禁用" onCancel={() => setTarget(null)}
        onConfirm={() => { const t = target!; setTarget(null); run(() => api.post(`/api/admin/users/${t.id}/disable`), "账号已禁用", load); }} />
    </div>
  );
}
