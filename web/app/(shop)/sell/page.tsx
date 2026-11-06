"use client";

import Link from "next/link";
import { ItemForm } from "@/components/ItemForm";
import { RequireLogin } from "@/components/RequireLogin";
import { useSession } from "@/components/session";
import { Badge, Card, Skeleton } from "@/components/ui";

/** 发布入口的前置条件由服务端判定（canPublish），这里只负责把缺的那一步摆出来，不给一个注定 403 的表单。 */
function Gate({ children }: { children: React.ReactNode }) {
  const { me } = useSession();
  if (!me) return <Skeleton className="h-64" />;
  if (me.canPublish) return <>{children}</>;

  const step = !me.campusVerified
    ? { title: "还需要完成校园认证", body: "认证用来确认在校身份，一个邮箱或学号只能认证一个账号。", href: "/verify", text: "去认证" }
    : me.sellerStatus === "PENDING"
      ? { title: "卖家资格正在审核中", body: "管理员处理完成后就能发布商品，结果会出现在通知里。", href: "/notifications", text: "查看通知" }
      : me.sellerStatus === "SUSPENDED"
        ? { title: "卖家资格已被取消", body: me.sellerRejectReason ?? "如有疑问请联系管理员。", href: "/notifications", text: "查看通知" }
        : { title: "还需要申请卖家资格", body: "提交姓名与常用面交地点，管理员审核通过后即可发布。", href: "/seller/apply", text: "去申请" };

  return (
    <Card className="mx-auto max-w-xl space-y-3">
      <Badge tone="amber">当前不能发布</Badge>
      <h2 className="text-lg font-semibold text-slate-900">{step.title}</h2>
      <p className="text-sm text-slate-600">{step.body}</p>
      <Link href={step.href} className="inline-block text-sm font-medium text-indigo-600 hover:text-indigo-500">{step.text} →</Link>
    </Card>
  );
}

export default function SellPage() {
  return (
    <RequireLogin>
      <h1 className="mb-6 text-center text-2xl font-bold text-slate-900">发布闲置</h1>
      <Gate>
        <ItemForm />
      </Gate>
    </RequireLogin>
  );
}
