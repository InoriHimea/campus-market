"use client";

import Link from "next/link";
import { use, useEffect, useState } from "react";
import { api, ApiError, type Report } from "@/lib/api";
import { RequireLogin } from "@/components/RequireLogin";
import { ReportDetails } from "@/components/ReportDetails";
import { Card, Skeleton } from "@/components/ui";

export default function ReportPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = use(params); const [report, setReport] = useState<Report | null>(null); const [error, setError] = useState("");
  useEffect(() => { setReport(null); setError(""); api.get<Report>(`/api/reports/${id}`).then(setReport).catch((e) => setError(e instanceof ApiError ? e.message : "无法加载举报详情")); }, [id]);
  return <RequireLogin><div className="mx-auto max-w-3xl space-y-5"><h1 className="text-2xl font-bold">举报详情</h1><Link href="/my/reports" className="inline-block text-sm text-indigo-700">举报记录与处罚申诉</Link>{error && <p role="alert" className="text-sm text-rose-700">{error}</p>}{!report && !error && <Skeleton className="h-40" />}{report && <Card><ReportDetails report={report} /></Card>}</div></RequireLogin>;
}
