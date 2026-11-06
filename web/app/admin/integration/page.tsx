"use client";

import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import { Badge, Card, inputCls, Skeleton } from "@/components/ui";

/**
 * 外部接口探针。这一页存在的原因是把「哪些第三方能力被抽象出来、当前是模拟还是真实」摆在明处：
 * 页面上每个结论都直接来自接口返回，没有任何本地写死的文字，因此不会出现"页面说已接入、后端其实没接"。
 */

interface Adapter { id: string; purpose: string; implementation: string; real: string }
interface Status { note: string; adapters: Adapter[]; realImplementations: string[]; limitations: string[] }
interface Identity { campus: boolean; matchedDomain: string; rule: string; simulated: boolean }
interface ReviewHit { rule: string; excerpt: string; risk: string }
interface ReviewResult { verdict: string; reviewable: boolean; hits: ReviewHit[]; simulated: boolean; note: string }
interface Rules { blockWords: string[]; reviewWords: string[]; linkMarkers: string[]; qrMarkers: string[]; imageReview: string; note: string }
interface ProcessResult { detectedFormat: string; width: number; height: number; processed: boolean; note: string }

const RISK_TONE: Record<string, "rose" | "amber" | "slate" | "emerald"> = {
  HIGH: "rose", MEDIUM: "amber", UNKNOWN: "slate", LOW: "emerald",
};

export default function IntegrationPage() {
  const [status, setStatus] = useState<Status | null>(null);
  const [rules, setRules] = useState<Rules | null>(null);
  const [value, setValue] = useState("zhangsan@stu.campus.edu.cn");
  const [kind, setKind] = useState("email");
  const [identity, setIdentity] = useState<Identity | null>(null);
  const [text, setText] = useState("全新未拆封，图书馆门口自提");
  const [review, setReview] = useState<ReviewResult | null>(null);
  const [image, setImage] = useState<ProcessResult | null>(null);
  const [err, setErr] = useState<string | null>(null);

  useEffect(() => {
    api.get<Status>("/api/admin/integration/status").then(setStatus).catch((e) => setErr(e.message));
    api.get<Rules>("/api/admin/integration/review/rules").then(setRules).catch(() => {});
  }, []);

  async function checkIdentity() {
    setIdentity(await api.get<Identity>(`/api/admin/integration/identity?kind=${kind}&value=${encodeURIComponent(value)}`));
  }

  async function runReview() {
    setReview(await api.post<ReviewResult>("/api/admin/integration/review/text", { text }));
  }

  async function pickImage(e: React.ChangeEvent<HTMLInputElement>) {
    const f = e.target.files?.[0];
    if (!f) return;
    const buf = new Uint8Array(await f.arrayBuffer());
    let bin = "";
    for (const b of buf) bin += String.fromCharCode(b);
    setImage(await api.post<ProcessResult>("/api/admin/integration/review/image", { base64: btoa(bin), contentType: f.type }));
  }

  if (err) return <p className="rounded-xl bg-rose-50 p-4 text-sm text-rose-700">{err}</p>;

  return (
    <div className="space-y-5">
      <h1 className="text-xl font-bold text-slate-900">外部接口</h1>
      <p className="rounded-xl bg-amber-50 px-4 py-2.5 text-xs text-amber-900">
        {status?.note ?? "正在读取接口实现状态…"} 数据库内的运营事件持久化不等于接入外部分析平台。
      </p>

      {!status && <Skeleton className="h-40" />}
      {status && (
        <Card className="overflow-x-auto !p-0">
          <table className="w-full text-left text-sm" data-stack>
            <thead className="bg-slate-50 text-xs text-slate-500">
              <tr><th className="px-4 py-3 font-medium">能力</th><th className="px-4 py-3 font-medium">用途</th><th className="px-4 py-3 font-medium">当前实现</th><th className="px-4 py-3 font-medium">真实接入</th></tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {status.adapters.map((a) => (
                <tr key={a.id}>
                  <td className="px-4 py-3 font-medium text-slate-900" data-label="能力">{a.id}</td>
                  <td className="px-4 py-3 text-slate-600" data-label="用途">{a.purpose}</td>
                  <td className="px-4 py-3" data-label="当前实现"><Badge tone={a.implementation === "simulated" ? "amber" : "emerald"}>{a.implementation}</Badge></td>
                  <td className="px-4 py-3 text-slate-500" data-label="真实接入">{a.real}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}

      <Card>
        <h2 className="mb-3 font-semibold text-slate-900">限制（由接口返回）</h2>
        <ul className="list-disc space-y-1 pl-5 text-sm text-slate-600">
          {status?.limitations.map((l) => <li key={l}>{l}</li>)}
        </ul>
      </Card>

      <div className="grid gap-4 lg:grid-cols-2">
        <Card>
          <h2 className="mb-3 font-semibold text-slate-900">校园身份校验</h2>
          <div className="flex flex-col gap-2 sm:flex-row">
            <select className={`${inputCls} sm:!w-32`} value={kind} onChange={(e) => setKind(e.target.value)}>
              <option value="email">邮箱</option>
              <option value="studentNo">学号</option>
            </select>
            <input className={inputCls} value={value} onChange={(e) => setValue(e.target.value)} />
            <button className="rounded-lg bg-indigo-600 px-3 py-2 text-sm font-medium text-white hover:bg-indigo-500" onClick={checkIdentity}>校验</button>
          </div>
          {identity && (
            <div className="mt-3 space-y-1 text-sm">
              <p>结论：<Badge tone={identity.campus ? "emerald" : "rose"}>{identity.campus ? "校园内" : "非校园"}</Badge></p>
              <p className="text-slate-500">依据：{identity.rule}</p>
              {identity.matchedDomain && <p className="text-slate-500">域名：{identity.matchedDomain}</p>}
              <p className="text-xs text-amber-700">{identity.simulated ? "模拟结果" : "真实结果"}</p>
            </div>
          )}
        </Card>

        <Card>
          <h2 className="mb-3 font-semibold text-slate-900">内容预审（文本）</h2>
          <textarea className={inputCls} rows={3} value={text} onChange={(e) => setText(e.target.value)} />
          <button className="mt-2 rounded-lg bg-indigo-600 px-3 py-2 text-sm font-medium text-white hover:bg-indigo-500" onClick={runReview}>预审</button>
          {review && (
            <div className="mt-3 space-y-2 text-sm">
              <p>结论：<Badge tone={RISK_TONE[review.verdict] ?? "slate"}>{review.verdict}</Badge>{review.reviewable && <span className="ml-2 text-xs text-slate-500">需人工复核</span>}</p>
              {review.hits.length === 0 && <p className="text-slate-500">无命中</p>}
              <ul className="space-y-1">
                {review.hits.map((h, i) => (
                  <li key={i} className="rounded-lg bg-slate-50 px-3 py-2 text-xs">
                    <Badge tone={RISK_TONE[h.risk] ?? "slate"}>{h.risk}</Badge>
                    <span className="ml-2 font-mono">{h.rule}</span>
                    {h.excerpt && <span className="ml-2 text-slate-500">{h.excerpt}</span>}
                  </li>
                ))}
              </ul>
              <p className="text-xs text-amber-700">{review.note}</p>
            </div>
          )}
        </Card>

        <Card>
          <h2 className="mb-3 font-semibold text-slate-900">图片检查（只认文件头）</h2>
          <input type="file" accept="image/*" onChange={pickImage} className="block w-full text-sm text-slate-600" />
          {image && (
            <div className="mt-3 space-y-1 text-sm">
              <p>格式：<span className="font-mono">{image.detectedFormat}</span> · {image.width}×{image.height}</p>
              <p>是否处理过：<Badge tone={image.processed ? "emerald" : "amber"}>{image.processed ? "是" : "否"}</Badge></p>
              <p className="text-xs text-slate-500">{image.note}</p>
            </div>
          )}
        </Card>

        <Card>
          <h2 className="mb-3 font-semibold text-slate-900">当前启用规则（数据库）</h2>
          {!rules && <Skeleton className="h-24" />}
          {rules && (
            <dl className="space-y-2 text-sm">
              <div><dt className="text-xs text-slate-400">直接拦截</dt><dd className="text-slate-700">{rules.blockWords.join("、")}</dd></div>
              <div><dt className="text-xs text-slate-400">转人工</dt><dd className="text-slate-700">{rules.reviewWords.join("、")}</dd></div>
              <div><dt className="text-xs text-slate-400">外链特征</dt><dd className="break-words text-slate-700">{rules.linkMarkers.join("、") || "已统一纳入数据库规则，不再单独分组"}</dd></div>
              <div><dt className="text-xs text-slate-400">二维码特征</dt><dd className="break-words text-slate-700">{rules.qrMarkers.join("、") || "已统一纳入数据库规则，不再单独分组"}</dd></div>
              <div><dt className="text-xs text-slate-400">图片识别</dt><dd className="text-rose-700">{rules.imageReview}</dd></div>
              <div><dt className="text-xs text-slate-400">规则说明</dt><dd className="break-words text-slate-700">{rules.note}</dd></div>
            </dl>
          )}
        </Card>
      </div>
    </div>
  );
}
