package com.campus.market.web;

import com.campus.market.service.BusinessException;
import com.campus.market.service.ContentBlockedException;
import com.campus.market.service.ForbiddenException;
import com.campus.market.service.ItemService;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 统一的错误响应：{"message": "...", "fields": {字段: 错误}}（fields 仅校验失败时出现）。
 * 状态码约定：业务规则被违反 409，参数校验/格式错误 400，不存在 404。401/403 由 Spring Security 产生。
 * 业务异常的消息本来就是写给用户看的；其余未预期异常只回固定文案，细节进日志，不把堆栈或 SQL 返回给浏览器。
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private final com.campus.market.service.AdminDenialAuditService denialAudits;

    public ApiExceptionHandler(com.campus.market.service.AdminDenialAuditService denialAudits) {
        this.denialAudits = denialAudits;
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Map<String, Object>> business(BusinessException e) {
        return body(HttpStatus.CONFLICT, e.getMessage(), null);
    }

    @ExceptionHandler(ContentBlockedException.class)
    public ResponseEntity<Map<String, Object>> contentBlocked(ContentBlockedException e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("message", e.getMessage());
        m.put("hits", e.getHits());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(m);
    }

    /** 已登录但缺少前置条件：403 + reason，前端据此给出具体引导（去认证 / 去申请 / 等待审核）。 */
    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<Map<String, Object>> forbidden(ForbiddenException e, jakarta.servlet.http.HttpServletRequest request) {
        if ("ADMIN_PERMISSION_DENIED".equals(e.getReason()) && CurrentUser.idOrNull() != null) {
            denialAudits.record(CurrentUser.idOrNull(), request.getMethod(), request.getRequestURI());
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("message", e.getMessage());
        m.put("reason", e.getReason());
        if ("ADMIN_PERMISSION_DENIED".equals(e.getReason())) m.put("code", e.getReason());
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(m);
    }

    @ExceptionHandler(ItemService.ItemNotFoundException.class)
    public ResponseEntity<Map<String, Object>> notFound(ItemService.ItemNotFoundException e) {
        return body(HttpStatus.NOT_FOUND, e.getMessage(), null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> noResource(NoResourceFoundException e) {
        return body(HttpStatus.NOT_FOUND, "资源不存在", null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> invalid(MethodArgumentNotValidException e) {
        Map<String, String> fields = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors().forEach(f -> fields.putIfAbsent(f.getField(), f.getDefaultMessage()));
        String first = fields.values().stream().findFirst().orElse("参数不合法");
        return body(HttpStatus.BAD_REQUEST, first, fields);
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class,
            org.springframework.http.converter.HttpMessageNotReadableException.class})
    public ResponseEntity<Map<String, Object>> badRequest(Exception e) {
        return body(HttpStatus.BAD_REQUEST, "请求参数缺失或格式不正确", null);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, Object>> tooLarge(MaxUploadSizeExceededException e) {
        return body(HttpStatus.PAYLOAD_TOO_LARGE, "上传文件过大，单张图片不能超过 3MB", null);
    }

    @ExceptionHandler({HttpRequestMethodNotSupportedException.class, HttpMediaTypeNotSupportedException.class})
    public ResponseEntity<Map<String, Object>> unsupported(Exception e) {
        return body(HttpStatus.METHOD_NOT_ALLOWED, "不支持的请求方式", null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> unexpected(Exception e) {
        log.error("未处理的异常", e);
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误", null);
    }

    private static ResponseEntity<Map<String, Object>> body(HttpStatus status, String message, Map<String, String> fields) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("message", message);
        if (fields != null) m.put("fields", fields);
        return ResponseEntity.status(status).body(m);
    }
}
