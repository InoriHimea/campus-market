package com.campus.market.service;

/**
 * 已登录但缺少某个权限（例如未通过校园认证就想发布商品）。与 {@link BusinessException}（规则冲突，409）区分：
 * 这类错误的正确状态码是 403，并且需要带一个机器可读的 {@code reason}，前端据此给出"去认证/去申请"的引导，
 * 而不是弹一句通用错误。Spring Security 的 403 只管角色；这一层管的是角色之内更细的前置条件。
 */
public class ForbiddenException extends RuntimeException {

    private final String reason;

    public ForbiddenException(String reason, String message) {
        super(message);
        this.reason = reason;
    }

    /** 机器可读的原因，例如 campus-unverified / seller-not-approved。 */
    public String getReason() {
        return reason;
    }
}
