"use client";

import { ItemForm } from "@/components/ItemForm";
import { RequireLogin } from "@/components/RequireLogin";

export default function SellPage() {
  return (
    <RequireLogin>
      <h1 className="mb-6 text-center text-2xl font-bold text-slate-900">发布闲置</h1>
      <ItemForm />
    </RequireLogin>
  );
}
