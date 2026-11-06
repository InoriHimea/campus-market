package com.campus.market.web;

import com.campus.market.domain.SellerApplication;
import com.campus.market.domain.User;
import com.campus.market.service.SellerApplicationService;
import com.campus.market.service.UserService;
import com.campus.market.web.dto.Dtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** 卖家资格申请（需求文档 3.4、8.11）。申请人视角：提交、查看自己的记录、撤回待审。 */
@RestController
@RequestMapping("/api/seller")
public class SellerApplicationApiController {

    public record ApplyRequest(
            @NotBlank(message = "请填写真实姓名") @Size(max = 30, message = "真实姓名最多 30 个字符") String realName,
            @Size(max = 20, message = "学号最多 20 个字符") String studentNo,
            @NotBlank(message = "请填写常用面交地点") @Size(max = 200, message = "面交地点最多 200 个字符") String meetPlaces,
            @Size(max = 50, message = "联系方式最多 50 个字符") String contact,
            boolean promise) {}

    private final SellerApplicationService applications;
    private final UserService users;

    public SellerApplicationApiController(SellerApplicationService applications, UserService users) {
        this.applications = applications;
        this.users = users;
    }

    @PostMapping("/applications")
    @ResponseStatus(HttpStatus.CREATED)
    public Dtos.SellerApplicationDto apply(@Valid @RequestBody ApplyRequest r) {
        Long id = CurrentUser.idOrNull();
        SellerApplication a = applications.apply(id, r.realName(), r.studentNo(), r.meetPlaces(), r.contact(),
                r.promise());
        return Dtos.SellerApplicationDto.of(a, users.get(id));
    }

    /** 自己的申请历史（含被驳回的旧记录），申请人只能看到自己的。 */
    @GetMapping("/applications/mine")
    public List<Dtos.SellerApplicationDto> mine() {
        Long id = CurrentUser.idOrNull();
        User me = users.get(id);
        return applications.mine(id).stream().map(a -> Dtos.SellerApplicationDto.of(a, me)).toList();
    }

    @PostMapping("/applications/{id:\\d+}/withdraw")
    public void withdraw(@PathVariable Long id) {
        applications.withdraw(CurrentUser.idOrNull(), id);
    }
}
