"use client";

import { use, useEffect, useState } from "react";
import { api, ApiError, type ItemDetail } from "@/lib/api";
import { ItemForm } from "@/components/ItemForm";
import { RequireLogin } from "@/components/RequireLogin";
import { Skeleton } from "@/components/ui";

export default function EditPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = use(params);
  const [item, setItem] = useState<ItemDetail | null>(null);
  const [err, setErr] = useState<string | null>(null);

  useEffect(() => {
    api.get<ItemDetail>(`/api/items/${id}`).then(setItem).catch((e) => setErr(e instanceof ApiError ? e.message : "加载失败"));
  }, [id]);

  return (
    <RequireLogin>
      <h1 className="mb-6 text-center text-2xl font-bold text-slate-900">编辑商品</h1>
      {err && <p className="text-center text-sm text-rose-600">{err}</p>}
      {!item && !err && <Skeleton className="mx-auto h-96 max-w-2xl" />}
      {item && !item.owner && <p className="text-center text-sm text-rose-600">只能编辑自己发布的商品</p>}
      {item?.owner && <ItemForm initial={item} />}
    </RequireLogin>
  );
}
