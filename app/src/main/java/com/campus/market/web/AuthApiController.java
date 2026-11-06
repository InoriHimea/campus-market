package com.campus.market.web;

import com.campus.market.config.AppUserDetails;
import com.campus.market.service.BusinessException;
import com.campus.market.service.CampusVerifyService;
import com.campus.market.service.UserService;
import com.campus.market.web.dto.Dtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/**
 * 身份相关接口。登录、登出由 Spring Security 的过滤器处理（POST /api/auth/login、/api/auth/logout，见 SecurityConfig），
 * 这里只负责"我是谁"和注册。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthApiController {

    public record RegisterRequest(
            @NotBlank(message = "请输入用户名")
            @Pattern(regexp = "^[A-Za-z0-9_]{3,20}$", message = "用户名为 3-20 位字母、数字或下划线") String username,
            @NotBlank(message = "请输入密码")
            @Size(min = 8, max = 50, message = "密码长度为 8-50 位") String password,
            @NotBlank(message = "请输入昵称")
            @Size(max = 20, message = "昵称最多 20 个字符") String nickname,
            @Size(max = 50, message = "联系方式最多 50 个字符") String contact) {}

    private final UserService userService;
    private final CampusVerifyService campusVerify;

    public AuthApiController(UserService userService, CampusVerifyService campusVerify) {
        this.userService = userService;
        this.campusVerify = campusVerify;
    }

    /** 当前登录用户。未登录的请求到不了这里：/api/** 在安全配置里要求已认证，未登录得到 401。 */
    @GetMapping("/me")
    public Dtos.Me me() {
        Long id = CurrentUser.idOrNull();
        return Dtos.Me.of(userService.get(id)).withCredential(campusVerify.maskedCredentialOf(id));
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Dtos.Me register(@Valid @RequestBody RegisterRequest r) {
        return Dtos.Me.of(userService.register(r.username(), r.password(), r.nickname().trim(), r.contact()));
    }
}
