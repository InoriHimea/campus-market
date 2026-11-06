// 前端与后端的接口契约。字段与后端 web/dto/Dtos.java 一一对应；枚举统一为 {code, label}，不在前端维护中文映射。

export interface Label { code: string; label: string }
export interface Me { id: number; username: string; nickname: string; role: "USER" | "ADMIN" }
export interface Seller { id: number; nickname: string }
export interface Category { id: number; name: string; sortOrder: number }
export interface Meetup { id: number; name: string; enabled: boolean; sortOrder: number }
export interface Announcement { id: number; title: string; content: string; createdAt: string }

export interface ItemCard {
  id: number; title: string; price: number; condition: Label; status: Label;
  category: string; cover: string | null; seller: Seller; createdAt: string;
}
export interface ItemDetail {
  id: number; title: string; description: string; price: number; condition: Label; status: Label;
  categoryId: number; category: string; images: string[]; seller: Seller; rejectReason: string | null;
  createdAt: string; owner: boolean; favorited: boolean;
}
export interface Page<T> { content: T[]; page: number; size: number; total: number; totalPages: number }
export interface CommentItem {
  id: number; author: Seller; content: string; reply: string | null; createdAt: string; repliedAt: string | null;
}
export interface Order {
  id: number; orderNo: string; itemId: number; itemTitle: string; itemCover: string | null; amount: number;
  status: Label; cancelReason: string | null; counterpart: string; counterpartContact: string | null;
  meetupPoint: string | null; hasVerifyCode: boolean; verifyFailures: number; verified: boolean;
  createdAt: string; paidAt: string | null; completedAt: string | null;
}
export interface UserRow {
  id: number; username: string; nickname: string; contact: string | null; role: string; enabled: boolean; createdAt: string;
}
export interface AuditRow {
  id: number; operator: string; action: string; targetType: string; targetId: number | null;
  detail: string | null; createdAt: string;
}

// 仪表盘（DashboardService）
export interface Kpi {
  users: number; onSaleItems: number; pendingItems: number; orders: number; completedOrders: number;
  turnover: number; paidAmount: number; paymentSucceeded: number; paymentFailed: number;
  refundedOrders: number; refundedAmount: number; escrowBalance: number; heldAmount: number;
}
export interface DayPoint { day: string; newOrders: number; completedOrders: number; turnover: number }
export interface Dashboard {
  kpi: Kpi; trend: DayPoint[]; orderStatus: Record<string, number>; itemStatus: Record<string, number>;
  topCategories: { name: string; count: number }[];
  recentAudits: { at: string; operator: string; action: string; targetType: string; targetId: number | null; detail: string | null }[];
}
export interface LedgerEntry { account: string; amount: number }
export interface LedgerTxn { id: number; kind: string; orderId: number; memo: string | null; createdAt: string; entries: LedgerEntry[] }
export interface LedgerView {
  escrow: number; channel: number; sellers: number; grandTotal: number; balanced: boolean; txns: LedgerTxn[];
}

export class ApiError extends Error {
  constructor(public status: number, message: string, public fields?: Record<string, string>) {
    super(message);
  }
}

let csrf: { headerName: string; token: string } | null = null;

async function loadCsrf(force = false) {
  if (!csrf || force) {
    const r = await globalThis.fetch("/api/csrf", { credentials: "same-origin", cache: "no-store" });
    const j = await r.json();
    csrf = { headerName: j.headerName, token: j.token };
  }
  return csrf;
}

/** 登录/登出会让后端换会话，令牌随之失效，调用后必须重取。 */
export function resetCsrf() { csrf = null; }

async function request<T>(method: string, path: string, body?: unknown, retried = false): Promise<T> {
  const headers: Record<string, string> = {};
  let payload: BodyInit | undefined;
  if (body instanceof FormData) payload = body;
  else if (body !== undefined) { headers["Content-Type"] = "application/json"; payload = JSON.stringify(body); }
  if (method !== "GET") { const t = await loadCsrf(); headers[t.headerName] = t.token; }

  const res = await globalThis.fetch(path, { method, headers, body: payload, credentials: "same-origin", cache: "no-store" });
  if (res.status === 403 && method !== "GET" && !retried) {
    // 令牌可能因会话轮换而过期：重取一次再试，仍 403 才是真的无权。
    await loadCsrf(true);
    return request<T>(method, path, body, true);
  }
  if (!res.ok) {
    const j = await res.json().catch(() => ({}));
    throw new ApiError(res.status, j.message ?? (res.status === 401 ? "请先登录" : res.status === 403 ? "无权访问" : `请求失败（${res.status}）`), j.fields);
  }
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

export const api = {
  get: <T,>(p: string) => request<T>("GET", p),
  post: <T,>(p: string, b?: unknown) => request<T>("POST", p, b),
  put: <T,>(p: string, b?: unknown) => request<T>("PUT", p, b),
  del: <T,>(p: string) => request<T>("DELETE", p),
};

export async function login(username: string, password: string): Promise<void> {
  const t = await loadCsrf(true);
  const res = await globalThis.fetch("/api/auth/login", {
    method: "POST", credentials: "same-origin",
    headers: { "Content-Type": "application/x-www-form-urlencoded", [t.headerName]: t.token },
    body: new URLSearchParams({ username: username.trim(), password }),
  });
  resetCsrf();
  if (res.ok) return;
  const j = await res.json().catch(() => ({ result: "error" }));
  const msg: Record<string, string> = {
    error: "用户名或密码错误", disabled: "该账号已被禁用，请联系管理员", locked: "登录失败次数过多，请稍后再试",
  };
  throw new ApiError(res.status, msg[j.result] ?? "登录失败");
}

export async function logout(): Promise<void> {
  await request<void>("POST", "/api/auth/logout");
  resetCsrf();
}

export const money = (v: number) => `${v < 0 ? "-" : ""}¥${Math.abs(Number(v)).toLocaleString("zh-CN", { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
export const when = (s: string | null) => (s ? s.replace("T", " ").slice(0, 16) : "—");
export const img = (name: string | null) => (name ? `/uploads/${name}` : null);
