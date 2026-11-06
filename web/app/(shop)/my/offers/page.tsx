"use client";
import { useState } from "react";
import { RequireLogin } from "@/components/RequireLogin";
import { OfferList } from "@/components/OfferList";

export default function OffersPage() {
  const [tab, setTab] = useState<"buy" | "sell">("buy");
  return <RequireLogin><div className="space-y-5"><h1 className="text-2xl font-bold">我的议价</h1><div className="flex flex-wrap gap-2" role="tablist" aria-label="报价视角">{(["buy", "sell"] as const).map((value) => <button key={value} role="tab" aria-selected={value === tab} className={`rounded-lg px-4 py-2 text-sm ${value === tab ? "bg-indigo-600 text-white" : "bg-white text-slate-700"}`} onClick={() => setTab(value)}>{value === "buy" ? "我发出的报价" : "我收到的报价"}</button>)}</div><OfferList tab={tab} seller={tab === "sell"} /></div></RequireLogin>;
}
