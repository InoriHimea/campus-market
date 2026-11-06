"use client";

import { useCallback, useEffect, useState } from "react";
import { api, when, type Page, type SellerApplicationRow } from "@/lib/api";
import { Badge, Button, Card, Pager, Skeleton, useAction } from "@/components/ui";

/** 卖家资格审核队列。资料里的真实姓名与学号只在这里显示——它是申请材料，不在商品页公开。 */
export default function SellerApplicationsPage() {
  const { busy, run } = useAction();
  const [data, setData] = useState<Page<SellerApplicationRow> | null>(null);
  const [page, setPage] = useState(0);
  const [rejecting, setRejecting] = useState<SellerApplicationRow | null>(null);
  const [reason, setReason] = useState("");

  const load = useCallback(() => api.get<Page<SellerApplicationRow>>(`/api/admin/seller-applications?page=${page}`).then(setData), [page]);
  useEffect(() => { load(); }, [load]);

  function reject() {
    const t = rejecting!;
    if (!reason.trim()) return;
    setRejecting(null);
    run(() => api.post(`/api/admin/seller-applications/${t.id}/reject`, { reason: reason.trim() }), "已驳回，申请人会收到通知", () => { setReason(""); load(); });
  }

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-xl font-bold text-slate-900">卖家资格审核</h1>
        <p className="mt-1 text-sm text-slate-500">通过后申请人才能发布商品。驳回必须填理由，申请人可以看到理由并修改重提。</p>
      </div>

      {!data && <Skeleton className="h-64" />}
      {data && data.content.length === 0 && (
        <p className="rounded-xl bg-slate-50 p-6 text-center text-sm text-slate-500">当前没有待审核的申请。</p>
      )}

      <div className="space-y-3">
        {data?.content.map((a) => (
          <Card key={a.id}>
            <div className="flex flex-wrap items-center gap-2">
              <Badge tone="amber">{a.statusLabel}</Badge>
              <span className="font-medium text-slate-900">{a.realName}</span>
              <span className="text-sm text-slate-500">{a.username}（{a.nickname}）</span>
              <span className="ml-auto text-xs text-slate-400">提交于 {when(a.createdAt)}</span>
            </div>
            <dl className="mt-3 grid gap-1 text-sm sm:grid-cols-2">
              <div><dt className="inline text-slate-500">学号：</dt><dd className="inline text-slate-800">{a.studentNo ?? "未填写"}</dd></div>
              <div><dt className="inline text-slate-500">联系方式：</dt><dd className="inline text-slate-800">{a.contact ?? "未填写"}</dd></div>
              <div className="sm:col-span-2"><dt className="inline text-slate-500">常用面交地点：</dt><dd className="inline text-slate-800">{a.meetPlaces}</dd></div>
            </dl>
            <div className="mt-3 flex gap-2">
              <Button size="sm" variant="success" disabled={busy}
                onClick={() => run(() => api.post(`/api/admin/seller-applications/${a.id}/approve`), "已通过，申请人会收到通知", load)}>通过</Button>
              <Button size="sm" variant="secondary" disabled={busy} onClick={() => { setRejecting(a); setReason(""); }}>驳回</Button>
            </div>
          </Card>
        ))}
      </div>

      {data && data.totalPages > 1 && <Pager page={data.page} totalPages={data.totalPages} onPage={setPage} />}

      {rejecting && (
        <div className="fixed inset-0 z-40 flex items-center justify-center bg-slate-900/40 p-4" role="dialog" aria-modal>
          <Card className="w-full max-w-md space-y-3">
            <h2 className="font-semibold text-slate-900">驳回「{rejecting.realName}」的申请</h2>
            <textarea className="block w-full rounded-lg px-3 py-2 text-sm ring-1 ring-inset ring-slate-300 focus:ring-2 focus:ring-indigo-600"
              rows={3} maxLength={200} value={reason} onChange={(e) => setReason(e.target.value)} placeholder="请填写驳回理由（申请人可见）" />
            <div className="flex justify-end gap-2">
              <Button size="sm" variant="secondary" onClick={() => setRejecting(null)}>取消</Button>
              <Button size="sm" variant="danger" disabled={!reason.trim()} onClick={reject}>确认驳回</Button>
            </div>
          </Card>
        </div>
      )}
    </div>
  );
}
