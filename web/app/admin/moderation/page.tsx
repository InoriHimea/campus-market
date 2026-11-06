"use client";

import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import { api, ApiError, img, when, type Page, type ReviewRow, type SensitiveWord } from "@/lib/api";
import { Badge, Button, Card, Confirm, Field, inputCls, Pager, Skeleton, useAction } from "@/components/ui";
import { ModerationEvidence } from "@/components/ModerationEvidence";
import { useSession } from "@/components/session";
import { hasPermission } from "@/lib/api";

const statuses = { PENDING: "待审核", APPROVED: "已通过", REJECTED: "已驳回", SUPERSEDED: "已被新版本替代" };
const targets = { ITEM: "商品", COMMENT: "留言", REPLY: "卖家回复", MESSAGE: "私信（仅此排队内容）", REVIEW: "交易评价（仅此排队内容）" };

export default function ModerationPage() {
  const { me } = useSession();
  const canConfigure = hasPermission(me, "CONFIG");
  const [words, setWords] = useState<SensitiveWord[]>([]);
  const [editing, setEditing] = useState<SensitiveWord | null>(null);
  const [word, setWord] = useState("");
  const [strategy, setStrategy] = useState<"BLOCK" | "REVIEW">("BLOCK");
  const [enabled, setEnabled] = useState(true);
  const [deleting, setDeleting] = useState<SensitiveWord | null>(null);
  const [status, setStatus] = useState("PENDING");
  const [page, setPage] = useState(0);
  const [queue, setQueue] = useState<Page<ReviewRow> | null>(null);
  const [error, setError] = useState("");
  const [rejecting, setRejecting] = useState<number | null>(null);
  const [reason, setReason] = useState("");
  const { busy, run } = useAction();

  const loadWords = useCallback(async () => setWords(await api.get<SensitiveWord[]>("/api/admin/moderation/words")), []);
  const loadQueue = useCallback(async () => {
    setQueue(null);
    try {
      setQueue(await api.get<Page<ReviewRow>>(`/api/admin/moderation/queue?page=${page}&status=${status}`));
      setError("");
    } catch (e) { setError(e instanceof ApiError ? e.message : "无法连接服务器"); }
  }, [page, status]);
  useEffect(() => { loadWords().catch((e) => setError(e instanceof ApiError ? e.message : "无法连接服务器")); }, [loadWords]);
  useEffect(() => { loadQueue(); }, [loadQueue]);

  function reset() { setEditing(null); setWord(""); setStrategy("BLOCK"); setEnabled(true); }
  async function save(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    await run(() => editing
      ? api.put(`/api/admin/moderation/words/${editing.id}`, { word: word.trim(), strategy, enabled })
      : api.post("/api/admin/moderation/words", { word: word.trim(), strategy }), "规则已保存，下一次提交立即生效", () => { reset(); loadWords(); });
  }

  return <div className="min-w-0 space-y-6">
    <div><h1 className="text-2xl font-bold text-slate-900">内容风控</h1><p className="mt-2 text-sm text-slate-600">文本依据当前已启用规则审核；BLOCK 拒绝保存，REVIEW 进入人工审核。图片结果为 UNKNOWN，必须由管理员人工查看，不代表已通过检测；未接入真实识别服务或 OCR。</p></div>
    {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}
    <Card className="space-y-4">
      <h2 className="text-lg font-semibold">敏感词规则</h2>
      {!canConfigure && <p className="text-sm text-slate-500">当前角色仅可查看规则，不可修改。</p>}
      {canConfigure && <form onSubmit={save} className="grid items-end gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <Field label="规则词"><input aria-label="规则词" className={inputCls} required value={word} onChange={(e) => setWord(e.target.value)} /></Field>
        <Field label="策略"><select aria-label="策略" className={inputCls} value={strategy} onChange={(e) => setStrategy(e.target.value as "BLOCK" | "REVIEW")}><option value="BLOCK">BLOCK · 拒绝保存</option><option value="REVIEW">REVIEW · 人工审核</option></select></Field>
        {editing && <label className="flex items-center gap-2 py-2 text-sm"><input type="checkbox" checked={enabled} onChange={(e) => setEnabled(e.target.checked)} />启用规则</label>}
        <div className="flex flex-wrap gap-2"><Button disabled={busy} type="submit">{editing ? "保存规则" : "新增规则"}</Button>{editing && <Button type="button" variant="secondary" onClick={reset}>取消编辑</Button>}</div>
      </form>}
      <div className="grid gap-3 sm:grid-cols-2">
        {words.map((w) => <div key={w.id} data-word-id={w.id} className="min-w-0 rounded-lg border border-slate-200 p-3">
          <p className="break-words font-medium">{w.word}</p><div className="mt-2 flex flex-wrap gap-2"><Badge tone={w.strategy === "BLOCK" ? "rose" : "amber"}>{w.strategy}</Badge><Badge tone={w.enabled ? "emerald" : "slate"}>{w.enabled ? "已启用" : "已停用"}</Badge></div>
          {canConfigure && <div className="mt-3 flex flex-wrap gap-2">
            <Button size="sm" variant="secondary" disabled={busy} onClick={() => { setEditing(w); setWord(w.word); setStrategy(w.strategy); setEnabled(w.enabled); }}>编辑</Button>
            <Button size="sm" variant="secondary" disabled={busy} onClick={() => run(() => api.put(`/api/admin/moderation/words/${w.id}`, { word: w.word, strategy: w.strategy, enabled: !w.enabled }), w.enabled ? "规则已停用" : "规则已启用", () => { if (editing?.id === w.id) reset(); loadWords(); })}>{w.enabled ? "停用" : "启用"}</Button>
            <Button size="sm" variant="danger" disabled={busy} onClick={() => setDeleting(w)}>删除</Button>
          </div>}
        </div>)}
      </div>
    </Card>
    <section className="space-y-4" aria-label="人工审核队列">
      <div className="flex flex-wrap items-end justify-between gap-3"><h2 className="text-lg font-semibold">审核队列与历史</h2><Field label="审核状态"><select aria-label="审核状态" className={inputCls} value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); setRejecting(null); }}>{Object.entries(statuses).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></Field></div>
      {!queue && !error && <Skeleton className="h-32" />}
      {queue?.content.map((row) => <Card key={row.id} className="min-w-0 space-y-3" >
        <div data-review-id={row.id} className="space-y-3">
          <div className="flex flex-wrap items-center gap-2"><Badge>{targets[row.targetType]} #{row.targetId}</Badge><Badge tone={row.status === "PENDING" ? "amber" : "slate"}>{statuses[row.status]}</Badge><Badge tone={row.risk === "UNKNOWN" ? "amber" : "slate"}>{row.risk}</Badge></div>
          <h3 className="break-words font-semibold">{row.title}</h3><p className="whitespace-pre-wrap break-words text-sm text-slate-700">{row.content}</p>
          <ModerationEvidence hits={row.hits} />
          {(row.risk === "UNKNOWN" || row.images.length > 0) && <p className="text-sm font-medium text-amber-800">图片 UNKNOWN · 请人工查看原图后决定，系统未作识别或 OCR。</p>}
          <div className="flex flex-wrap gap-3">{(row.targetType === "MESSAGE" ? [] : row.images).map((name) => <a key={name} href={img(name)!} target="_blank" rel="noreferrer" className="max-w-full">
            {/* eslint-disable-next-line @next/next/no-img-element */}
            <img src={img(name)!} alt="待人工审核原图" className="h-28 w-36 max-w-full rounded-lg object-cover ring-1 ring-slate-200" />
          </a>)}</div>
          {row.targetType === "MESSAGE" && row.imageUrl && <a href={row.imageUrl} target="_blank" rel="noreferrer" className="inline-block max-w-full"><img src={row.imageUrl} alt="本条排队私信图片" className="max-h-64 max-w-full rounded-lg ring-1 ring-slate-200" /></a>}
          {row.targetType === "MESSAGE" && <p className="text-xs text-slate-500">仅展示本条提交审核的消息，不提供会话浏览权限。</p>}
          {row.targetType === "REVIEW" && <p className="text-xs text-slate-500">仅审核本条评价，审核通过不代表双盲已解锁。关联订单 #{row.orderId ?? "—"}</p>}
          <p className="text-xs text-slate-500">提交：{when(row.createdAt)} · 处理：{when(row.reviewedAt)}</p>
          {row.reason && <p className="break-words text-sm text-rose-700">处理原因：{row.reason}</p>}
          <Link href={`/items/${row.itemId}`} className="inline-block text-sm text-indigo-700">查看关联商品</Link>
          {row.status === "PENDING" && <div className="space-y-3">
            <div className="flex flex-wrap gap-2"><Button variant="success" disabled={busy} onClick={() => run(() => api.post(`/api/admin/moderation/queue/${row.id}/approve`), "已通过并更新实际内容状态", () => { setRejecting(null); loadQueue(); })}>审核通过</Button><Button variant="danger" disabled={busy} onClick={() => { setRejecting(row.id); setReason(""); }}>驳回</Button></div>
            {rejecting === row.id && <form className="space-y-2" onSubmit={(e) => { e.preventDefault(); run(() => api.post(`/api/admin/moderation/queue/${row.id}/reject`, { reason: reason.trim() }), "已驳回", () => { setRejecting(null); setReason(""); loadQueue(); }); }}>
              <Field label="驳回原因（最多 200 字）"><textarea className={inputCls} required maxLength={200} value={reason} onChange={(e) => setReason(e.target.value)} /></Field>
              <div className="flex gap-2"><Button type="submit" variant="danger" disabled={busy || !reason.trim()}>确认驳回</Button><Button type="button" variant="secondary" onClick={() => setRejecting(null)}>取消</Button></div>
            </form>}
          </div>}
        </div>
      </Card>)}
      {queue?.content.length === 0 && <p className="py-6 text-center text-sm text-slate-500">此状态下暂无审核记录</p>}
      {queue && <Pager page={page} totalPages={queue.totalPages} onPage={setPage} />}
    </section>
    <Confirm open={!!deleting} title="删除敏感词规则？" body={deleting?.word} danger onCancel={() => setDeleting(null)} onConfirm={() => { if (deleting) run(() => api.del(`/api/admin/moderation/words/${deleting.id}`), "规则已删除", () => { if (editing?.id === deleting.id) reset(); setDeleting(null); loadWords(); }); }} />
  </div>;
}
