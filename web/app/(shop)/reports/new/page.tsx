"use client";

import { Suspense, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { api, ApiError, type Report } from "@/lib/api";
import { RequireLogin } from "@/components/RequireLogin";
import { Button, Card, Field, inputCls } from "@/components/ui";

function NewReport() {
  const query = useSearchParams(); const router = useRouter();
  const [targetType, setTargetType] = useState(query.get("targetType") ?? "ITEM");
  const [targetId, setTargetId] = useState(query.get("targetId") ?? "");
  const [reason, setReason] = useState(""); const [evidence, setEvidence] = useState<File | null>(null);
  const [error, setError] = useState(""); const [busy, setBusy] = useState(false);
  async function submit(e: React.FormEvent) {
    e.preventDefault(); if (busy) return; setError("");
    if (evidence && (evidence.size > 3 * 1024 * 1024 || !["image/jpeg", "image/png", "image/webp", "image/gif"].includes(evidence.type))) { setError("证据须为 JPEG、PNG、WebP 或 GIF 图片，最大 3 MiB"); return; }
    setBusy(true);
    try { const form = new FormData(); form.append("targetType", targetType); form.append("targetId", targetId); form.append("reason", reason.trim()); if (evidence) form.append("evidence", evidence); await api.post<Report>("/api/reports", form); router.push("/my/reports"); }
    catch (e) { setError(e instanceof ApiError ? e.message : "举报提交失败"); } finally { setBusy(false); }
  }
  return <div className="mx-auto max-w-xl space-y-5"><h1 className="text-2xl font-bold">提交举报</h1><p className="text-sm text-slate-600">请提供真实理由。不能举报自己；同一对象只能举报一次。私信仅能举报自己会话中对方已通过审核的消息。证据不会成为公开图片。</p>
    {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}
    <Card><form className="space-y-4" onSubmit={submit}>
      <Field label="举报对象类型"><select aria-label="举报对象类型" className={inputCls} value={targetType} onChange={(e) => setTargetType(e.target.value)}><option value="ITEM">商品</option><option value="USER">用户</option><option value="MESSAGE">私信消息</option></select></Field>
      <Field label="对象编号"><input aria-label="对象编号" className={inputCls} type="number" min="1" step="1" required value={targetId} onChange={(e) => setTargetId(e.target.value)} /></Field>
      <Field label="举报理由（最多 1000 字）"><textarea aria-label="举报理由" className={inputCls} rows={5} maxLength={1000} required value={reason} onChange={(e) => setReason(e.target.value)} /></Field>
      <Field label="私密图片证据（可选，最大 3 MiB）"><input aria-label="私密图片证据" type="file" accept="image/jpeg,image/png,image/webp,image/gif" className="block w-full min-w-0 text-sm" onChange={(e) => setEvidence(e.target.files?.[0] ?? null)} /></Field>
      <Button type="submit" disabled={busy || !reason.trim()}>{busy ? "提交中…" : "提交举报"}</Button>
    </form></Card></div>;
}
export default function NewReportPage() { return <RequireLogin><Suspense><NewReport /></Suspense></RequireLogin>; }
