package com.campus.market.service;

/** 业务规则被违反（例如商品已被买走、无权操作）。消息会直接展示给用户。 */
public class BusinessException extends RuntimeException {
    public BusinessException(String message) {
        super(message);
    }
}
