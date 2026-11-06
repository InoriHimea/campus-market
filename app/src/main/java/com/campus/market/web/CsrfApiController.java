package com.campus.market.web;

import java.util.Map;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 给前端取 CSRF 令牌。令牌与会话绑定，取令牌的这次请求也会让后端建立会话并下发会话 Cookie；
 * 之后写请求带 Cookie 和 X-CSRF-TOKEN 头即可。这个接口只返回令牌本身，不返回任何用户信息，所以对未登录用户开放；
 * 不放宽 CSRF 校验，提交时仍然必须带令牌。
 */
@RestController
public class CsrfApiController {

    @GetMapping("/api/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("parameterName", token.getParameterName(), "headerName", token.getHeaderName(),
                "token", token.getToken());
    }
}
