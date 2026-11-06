"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { api, ApiError, img, type Category, type ItemDetail, type ModerationHit } from "@/lib/api";
import { useSession } from "@/components/session";
import { Button, Card, Field, inputCls } from "@/components/ui";
import { ModerationEvidence } from "@/components/ModerationEvidence";

const CONDITIONS = [
  { code: "NEW", label: "全新" }, { code: "LIKE_NEW", label: "九成新" },
  { code: "GOOD", label: "八成新" }, { code: "FAIR", label: "有使用痕迹" },
];

/** 发布与编辑共用：编辑时带 initial，不选新图片则保留原图；选了就整体替换。 */
export function ItemForm({ initial }: { initial?: ItemDetail }) {
  const router = useRouter();
  const { toast } = useSession();
  const [cats, setCats] = useState<Category[]>([]);
  const [files, setFiles] = useState<File[]>([]);
  const [previews, setPreviews] = useState<string[]>([]);
  const [errs, setErrs] = useState<Record<string, string>>({});
  const [msg, setMsg] = useState<string | null>(null);
  const [hits, setHits] = useState<ModerationHit[]>([]);
  const [busy, setBusy] = useState(false);

  useEffect(() => { api.get<Category[]>("/api/categories").then(setCats).catch(() => {}); }, []);
  useEffect(() => {
    const urls = files.map((f) => URL.createObjectURL(f));
    setPreviews(urls);
    return () => urls.forEach((u) => URL.revokeObjectURL(u));
  }, [files]);

  function pick(e: React.ChangeEvent<HTMLInputElement>) {
    const list = Array.from(e.target.files ?? []);
    if (list.length > 3) { toast("err", "最多上传 3 张图片"); e.target.value = ""; return; }
    if (list.some((f) => f.size > 3 * 1024 * 1024)) { toast("err", "单张图片不能超过 3MB"); e.target.value = ""; return; }
    setFiles(list);
  }

  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (busy) return;
    const draft = initial?.status.code === "DRAFT" || (!initial && (e.nativeEvent as SubmitEvent).submitter?.getAttribute("value") === "draft");
    if (!draft && files.length === 0 && !initial?.images.length) {
      setMsg("提交审核需要 1–3 张图片；也可以先保存草稿。");
      return;
    }
    setBusy(true);
    setErrs({});
    setMsg(null);
    setHits([]);
    const f = new FormData(e.currentTarget);
    f.delete("images");
    files.forEach((x) => f.append("images", x));
    f.set("draft", String(draft));
    f.set("negotiable", String(f.get("negotiable") === "on"));
    try {
      if (initial) await api.put(`/api/items/${initial.id}`, f);
      else await api.post("/api/items", f);
      toast("ok", draft ? "草稿已保存，尚未提交审核" : initial ? "修改成功，商品已重新进入待审核" : "发布成功，等待管理员审核后上架");
      router.push("/my/items");
    } catch (err) {
      if (err instanceof ApiError) { setErrs(err.fields ?? {}); setMsg(err.fields ? null : err.message); setHits(err.hits); }
      else setMsg("无法连接服务器");
    } finally {
      setBusy(false);
    }
  }

  return (
    <Card className="mx-auto max-w-2xl">
      <form className="space-y-5" onSubmit={submit}>
        <Field label="标题" error={errs.title}><input name="title" required maxLength={80} defaultValue={initial?.title} className={inputCls} /></Field>
        <Field label="描述" error={errs.description}><textarea name="description" required maxLength={2000} rows={5} defaultValue={initial?.description} className={inputCls} /></Field>
        <div className="grid gap-4 sm:grid-cols-3">
          <Field label="价格（元）" error={errs.price}><input name="price" required inputMode="decimal" defaultValue={initial?.price} className={inputCls} /></Field>
          <Field label="分类" error={errs.categoryId}>
            <select name="categoryId" required defaultValue={initial?.categoryId ?? ""} className={inputCls}>
              <option value="" disabled>请选择</option>
              {cats.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
            </select>
          </Field>
          <Field label="成色" error={errs.condition}>
            <select name="condition" required defaultValue={initial?.condition.code ?? ""} className={inputCls}>
              <option value="" disabled>请选择</option>
              {CONDITIONS.map((c) => <option key={c.code} value={c.code}>{c.label}</option>)}
            </select>
          </Field>
        </div>
        <label className="flex items-center gap-2 text-sm text-slate-700">
          <input type="checkbox" name="negotiable" defaultChecked={initial?.negotiable ?? false} className="h-4 w-4 accent-indigo-600" />
          接受议价
        </label>
        {initial?.status.code === "DRAFT" && <p className="text-sm text-indigo-700">保存修改后仍为草稿，请到“我的发布”提交审核。</p>}
        <Field label={initial ? "图片（不选则保留原图，选择则整体替换）" : "图片（审核需 1–3 张，草稿可不传；单张 ≤ 3MB）"} error={errs.images}>
          <input type="file" name="images" accept="image/jpeg,image/png,image/gif,image/webp" multiple onChange={pick}
            className="block w-full text-sm text-slate-600 file:mr-3 file:rounded-lg file:border-0 file:bg-indigo-50 file:px-3 file:py-2 file:text-sm file:font-medium file:text-indigo-700 hover:file:bg-indigo-100" />
        </Field>
        <div className="flex flex-wrap gap-3">
          {previews.map((p) => (
            // eslint-disable-next-line @next/next/no-img-element
            <img key={p} src={p} alt="待上传预览" className="h-24 w-32 rounded-lg object-cover ring-1 ring-slate-200" />
          ))}
          {previews.length === 0 && initial?.images.map((n) => (
            // eslint-disable-next-line @next/next/no-img-element
            <img key={n} src={img(n)!} alt="当前图片" className="h-24 w-32 rounded-lg object-cover opacity-80 ring-1 ring-slate-200" />
          ))}
        </div>
        {msg && <p role="alert" className="rounded-lg bg-rose-50 p-2.5 text-sm text-rose-700">{msg}</p>}
        <ModerationEvidence hits={hits} />
        <div className="flex flex-wrap justify-end gap-2">
          <Button type="button" variant="secondary" onClick={() => router.back()}>取消</Button>
          {!initial && <Button type="submit" name="action" value="draft" variant="secondary" disabled={busy}>保存草稿</Button>}
          <Button type="submit" name="action" value="publish" disabled={busy}>{busy ? "提交中…" : initial?.status.code === "DRAFT" ? "保存草稿" : initial ? "保存修改" : "提交审核"}</Button>
        </div>
      </form>
    </Card>
  );
}
