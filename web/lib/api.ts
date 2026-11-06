// 前端与后端的接口契约。字段与后端 web/dto/Dtos.java 一一对应；枚举统一为 {code, label}，不在前端维护中文映射。

export interface Label { code: string; label: string }
export type AdminRole = "NONE" | "REVIEWER" | "SUPPORT" | "SUPER";
export function hasPermission(me: Me | null, permission: string) { return me?.role === "ADMIN" && me.adminPermissions.includes(permission); }
export const adminPagePermissions: Record<string, string> = {
  "/admin": "DASHBOARD", "/admin/items": "REVIEW", "/admin/moderation": "REVIEW", "/admin/seller-applications": "REVIEW",
  "/admin/reports": "SUPPORT", "/admin/appeals": "SUPPORT", "/admin/users": "USERS", "/admin/categories": "CONFIG",
  "/admin/meetups": "CONFIG", "/admin/announcements": "CONFIG", "/admin/ledger": "LEDGER", "/admin/audit": "AUDIT", "/admin/integration": "INTEGRATION",
  "/admin/operations": "INTEGRATION",
};
export interface Me {
  id: number; username: string; nickname: string; role: "USER" | "ADMIN";
  adminRole: AdminRole; adminPermissions: string[];
  /** 校园认证与卖家资格决定"我的"页和发布入口显示哪种引导，服务端已算好 canPublish。 */
  campusVerified: boolean; campusCredential: string | null;
  sellerStatus: "NONE" | "PENDING" | "APPROVED" | "REJECTED" | "SUSPENDED";
  sellerStatusLabel: string; sellerRejectReason: string | null; canPublish: boolean;
}
export interface Seller { id: number; nickname: string }
export interface Category { id: number; name: string; sortOrder: number }
export interface Meetup { id: number; name: string; enabled: boolean; sortOrder: number }
export interface Announcement { id: number; title: string; content: string; createdAt: string }

export interface ItemLifecycle {
  originPrice: number | null; refreshedAt: string | null; expireAt: string | null;
  offShelfReason: string | null; negotiable: boolean;
}

export interface ItemCard extends ItemLifecycle {
  id: number; title: string; price: number; condition: Label; status: Label;
  category: string; cover: string | null; seller: Seller; createdAt: string;
}
export interface ItemDetail extends ItemLifecycle {
  id: number; title: string; description: string; price: number; condition: Label; status: Label;
  categoryId: number; category: string; images: string[]; seller: Seller; rejectReason: string | null;
  createdAt: string; owner: boolean; favorited: boolean;
}
export interface Page<T> { content: T[]; page: number; size: number; total: number; totalPages: number }
export interface CommentItem {
  id: number; author: Seller; content: string; reply: string | null; createdAt: string; repliedAt: string | null;
  moderationStatus: string; replyModerationStatus: string | null;
}
export interface Order {
  id: number; orderNo: string; itemId: number; itemTitle: string; itemCover: string | null; amount: number;
  status: Label; cancelReason: string | null; counterpart: string; counterpartContact: string | null;
  meetupPoint: string | null; hasVerifyCode: boolean; verifyFailures: number; verified: boolean;
  createdAt: string; paidAt: string | null; completedAt: string | null;
  counterpartUserId: number;
}

export interface Conversation {
  id: number; itemId: number; itemTitle: string; itemCover: string | null; itemPrice: number; negotiable: boolean;
  buyerId: number; sellerId: number; counterpart: string; unread: number; lastMessageAt: string | null;
}
export interface ChatMessage {
  id: number; conversationId: number; senderId: number; kind: "TEXT" | "IMAGE" | "SYSTEM";
  content: string | null; imageUrl: string | null; moderationStatus: string; createdAt: string;
}
export interface MessagePage { content: ChatMessage[]; nextSince: number; hasMore: boolean }
export interface PriceOffer {
  id: number; itemId: number; buyerId: number; buyerNickname: string; amount: number;
  status: "PENDING" | "ACCEPTED" | "REJECTED" | "EXPIRED"; expiresAt: string;
  orderId: number | null; meetupPointId: number;
}
export interface Appointment {
  id: number; orderId: number; pointId: number; pointName: string; scheduledAt: string;
  status: "PROPOSED" | "CONFIRMED" | "CANCELLED"; proposerId: number;
}
export interface UserRow {
  id: number; username: string; nickname: string; contact: string | null; role: string; enabled: boolean; createdAt: string;
  adminRole: AdminRole;
}
export interface SellerApplicationRow {
  id: number; userId: number; username: string; nickname: string; realName: string; studentNo: string | null;
  meetPlaces: string; contact: string | null; status: string; statusLabel: string;
  rejectReason: string | null; createdAt: string; reviewedAt: string | null;
}
export interface NotificationRow {
  id: number; type: string; typeLabel: string; title: string; body: string; link: string | null;
  read: boolean; createdAt: string;
}
export interface NotificationPageData { page: Page<NotificationRow>; unread: number }
export interface CodeSent { validSeconds: number; simulated: boolean; note: string; debugCode: string | null }

export interface AuditRow {
  id: number; operator: string; action: string; targetType: string; targetId: number | null;
  operatorId?: number | null;
  detail: string | null; createdAt: string;
}

export interface ModerationHit { rule: string; excerpt: string; risk: string }
export interface SensitiveWord {
  id: number; word: string; strategy: "BLOCK" | "REVIEW"; enabled: boolean; createdAt: string;
}
export interface ReviewRow {
  id: number; targetType: "ITEM" | "COMMENT" | "REPLY" | "MESSAGE" | "REVIEW"; targetId: number; itemId: number; orderId?: number | null;
  title: string; content: string; images: string[]; imageUrl?: string | null; risk: "LOW" | "MEDIUM" | "HIGH" | "UNKNOWN";
  hits: ModerationHit[]; status: "PENDING" | "APPROVED" | "REJECTED" | "SUPERSEDED";
  createdAt: string; reviewedAt: string | null; reason: string | null;
}

export interface OrderReview {
  id: number; orderId: number; fromUserId: number; toUserId: number; fromNickname: string;
  rating: number; tags: string[]; content: string; createdAt: string; visibleAt: string;
  moderationStatus?: string;
}
export interface CreditEvent { id: number; delta: number; reasonCode: string; refId: number; createdAt: string }
export interface CreditProfile { userId: number; nickname: string; score: number; events: CreditEvent[] }
export interface Appeal {
  id: number; reportId: number; userId: number; content: string; status: "PENDING" | "APPROVED" | "REJECTED";
  resolution: string | null; createdAt: string; handledAt: string | null;
}
export type ReportAction = "NONE" | "CREDIT" | "OFF_SHELF" | "HIDE_MESSAGE";
export interface Report {
  id: number; targetType: "ITEM" | "USER" | "MESSAGE"; targetId: number; targetUserId: number;
  reporterId: number; reporterNickname: string; reason: string; status: "PENDING" | "DISMISSED" | "UPHELD" | "REVERSED";
  priority: "NORMAL" | "HIGH"; resolution: string | null; action: ReportAction; evidenceUrl: string | null;
  createdAt: string; handledAt: string | null; appeal: Appeal | null; targetContent?: string;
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

export interface OperationCounts { browse: number; detail: number; order: number; payment: number }
export interface OperationsReport {
  enabled: boolean; totals: OperationCounts;
  items: (OperationCounts & { itemId: number; title: string })[];
  review: { count: number; p50Seconds: number | null; p90Seconds: number | null };
  notifications: { inApp: boolean; email: boolean; sms: boolean; note: string };
}

export class ApiError extends Error {
  constructor(public status: number, message: string, public fields?: Record<string, string>, public hits: ModerationHit[] = []) {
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
  if (!res.ok) {
    const j = await res.json().catch(() => ({}));
    if (res.status === 403 && j.code === "CSRF_INVALID" && method !== "GET" && !retried) {
      await loadCsrf(true);
      return request<T>(method, path, body, true);
    }
    const message = j.message ?? (res.status === 401 ? "请先登录" : res.status === 403 ? "无权访问：当前角色没有此操作权限" : `请求失败（${res.status}）`);
    if (res.status === 403 && path !== "/api/auth/me" && typeof window !== "undefined") window.dispatchEvent(new CustomEvent("session-permission-denied", { detail: message }));
    throw new ApiError(res.status, message, j.fields, j.hits ?? []);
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

/** Best effort only: analytics failures must never affect browsing or session UI. */
export async function recordItemExposure(event: "item.browse" | "item.detail", itemId: number): Promise<void> {
  try {
    const token = await loadCsrf();
    await globalThis.fetch("/api/analytics/events", {
      method: "POST", credentials: "same-origin", cache: "no-store",
      headers: { "Content-Type": "application/json", [token.headerName]: token.token },
      body: JSON.stringify({ event, itemId }),
    });
  } catch { /* Analytics is optional; do not retry or interrupt the visitor. */ }
}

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
