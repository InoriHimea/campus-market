"use client";

import { useCallback, useEffect, useState } from "react";
import { api, hasPermission, when, type AdminRole, type UserRow } from "@/lib/api";
import { Badge, Button, Card, Confirm, inputCls, Skeleton, useAction } from "@/components/ui";
import { useSession } from "@/components/session";

export default function UsersPage() {
  const { busy, run } = useAction();
  const { me, refresh } = useSession();
  const [roleTarget, setRoleTarget] = useState<UserRow | null>(null);
  const [adminRole, setAdminRole] = useState<AdminRole>("NONE");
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
                  <td className="px-4 py-3" data-label="角色">{u.role === "ADMIN" ? <Badge tone="indigo">{u.adminRole}</Badge> : "用户"}</td>
                  <td className="px-4 py-3" data-label="状态">{u.enabled ? <Badge tone="emerald">正常</Badge> : <Badge tone="rose">已禁用</Badge>}</td>
                  <td className="px-4 py-3 text-slate-500" data-label="注册时间">{when(u.createdAt)}</td>
                  <td className="px-4 py-3 text-right" data-label="操作">
                    {u.role !== "ADMIN" && (u.enabled
                      ? <Button size="sm" variant="secondary" disabled={busy} onClick={() => setTarget(u)}>禁用</Button>
                      : <Button size="sm" variant="secondary" disabled={busy} onClick={() => run(() => api.post(`/api/admin/users/${u.id}/enable`), "账号已启用", load)}>启用</Button>)}
                    {hasPermission(me, "ROLE_MANAGE") && <Button size="sm" variant="secondary" disabled={busy} onClick={() => { setRoleTarget(u); setAdminRole(u.adminRole); }}>设置管理角色</Button>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}
      {roleTarget && hasPermission(me, "ROLE_MANAGE") && <Card><form className="space-y-3" onSubmit={(e) => { e.preventDefault(); run(() => api.put(`/api/admin/users/${roleTarget.id}/admin-role`, { adminRole }), "管理角色已更新", async () => { setRoleTarget(null); await refresh(); await load(); }); }}>
        <h2 className="font-semibold">设置 {roleTarget.username} 的管理角色</h2>
        <label className="block text-sm">管理角色<select aria-label="管理角色" className={inputCls} value={adminRole} onChange={(e) => setAdminRole(e.target.value as AdminRole)}><option value="NONE">普通用户（移除管理权限）</option><option value="REVIEWER">REVIEWER · 审核员</option><option value="SUPPORT">SUPPORT · 客服</option><option value="SUPER">SUPER · 超级管理员</option></select></label>
        <p className="text-sm text-slate-500">更改对现有登录会话立即生效。最后一位启用的超级管理员不可降级。</p>
        <div className="flex flex-wrap gap-2"><Button type="submit" disabled={busy}>保存管理角色</Button><Button type="button" variant="secondary" onClick={() => setRoleTarget(null)}>取消</Button></div>
      </form></Card>}
      <Confirm open={!!target} danger title="确认禁用该账号？" body={target ? `${target.username} 将立即被踢下线且无法登录。` : ""} confirmText="禁用" onCancel={() => setTarget(null)}
        onConfirm={() => { const t = target!; setTarget(null); run(() => api.post(`/api/admin/users/${t.id}/disable`), "账号已禁用", load); }} />
    </div>
  );
}
