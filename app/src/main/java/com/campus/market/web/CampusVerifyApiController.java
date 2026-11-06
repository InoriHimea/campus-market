package com.campus.market.web;

import com.campus.market.domain.CampusCredential;
import com.campus.market.domain.User;
import com.campus.market.integration.Simulated;
import com.campus.market.integration.VerificationCodeSender;
import com.campus.market.service.CampusVerifyService;
import com.campus.market.web.dto.Dtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

/**
 * 校园认证（需求文档 3.1、4.1、8.5）。需要登录：认证的对象是当前账号，不接受"替别人认证"。
 *
 * <p>响应里带 {@code simulated}：下发的验证码是本地派生的，没有发任何邮件或短信。
 * 这一点必须在接口层就说清楚，否则前端与答辩演示都容易误以为真的接了学校系统。
 */
@RestController
@RequestMapping("/api/auth/campus")
public class CampusVerifyApiController {

    public record VerifyRequest(
            @NotBlank(message = "请选择认证方式") String kind,
            @NotBlank(message = "请填写邮箱或学号") @Size(max = 60, message = "内容过长") String value) {}

    public record ConfirmRequest(
            @NotBlank(message = "请选择认证方式") String kind,
            @NotBlank(message = "请填写邮箱或学号") @Size(max = 60, message = "内容过长") String value,
            @NotBlank(message = "请输入验证码") @Size(max = 6, message = "验证码为 6 位数字") String code) {}

    public record SendResponse(int validSeconds, boolean simulated, String note, String debugCode) {}

    private final CampusVerifyService campusVerify;

    public CampusVerifyApiController(CampusVerifyService campusVerify) {
        this.campusVerify = campusVerify;
    }

    /** 下发验证码。模拟实现下 debugCode 就是验证码本身，供本机演示；真实实现必须去掉这个字段。 */
    @PostMapping("/code")
    public SendResponse sendCode(@Valid @RequestBody VerifyRequest r) {
        VerificationCodeSender.SendResult res = campusVerify.sendCode(CurrentUser.idOrNull(), kindOf(r.kind()), r.value());
        return new SendResponse(res.validSeconds(), res.simulated(), Simulated.NOTE, res.code());
    }

    /** 提交验证码完成认证，返回更新后的用户视图（前端据此切换入口，不必再请求一次 /me）。 */
    @PostMapping("/confirm")
    public Dtos.Me confirm(@Valid @RequestBody ConfirmRequest r) {
        User u = campusVerify.verify(CurrentUser.idOrNull(), kindOf(r.kind()), r.value(), r.code());
        return Dtos.Me.of(u).withCredential(campusVerify.maskedCredentialOf(u.getId()));
    }

    private static CampusCredential.Kind kindOf(String v) {
        try {
            return CampusCredential.Kind.valueOf(v.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (RuntimeException e) {
            throw new com.campus.market.service.BusinessException("认证方式只能是 EMAIL 或 STUDENT_NO");
        }
    }
}
