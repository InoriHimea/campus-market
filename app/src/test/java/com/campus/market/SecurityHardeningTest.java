package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.User;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 测试配置：连续失败 3 次锁定 10 分钟（application-test.properties）。 */
class SecurityHardeningTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;

    private MockHttpServletRequestBuilder login(String user, String pass) {
        return post("/api/auth/login").with(csrf()).param("username", user).param("password", pass);
    }

    private void badLogin(String name) throws Exception {
        mvc.perform(login(name, "wrong-password-x")).andExpect(status().isUnauthorized());
    }

    private Integer failures(String name) {
        return jdbc.query("select failures from login_attempts where username = ?",
                rs -> rs.next() ? rs.getInt(1) : null, name);
    }

    @Test
    @DisplayName("连续输错 3 次后锁定：之后即使密码正确也被拒绝（429），且不进入认证")
    void locksAfterRepeatedFailures() throws Exception {
        userService.register("victim", "Secret#12345", "受害者", null);
        badLogin("victim");
        badLogin("victim");
        assertThat(failures("victim")).isEqualTo(2);
        mvc.perform(login("victim", "wrong-password-x")).andExpect(status().isUnauthorized());

        mvc.perform(login("victim", "Secret#12345")).andExpect(status().isTooManyRequests());
        assertThat(throttleService.isLocked("victim")).isTrue();
    }

    @Test
    @DisplayName("锁定到期后可正常登录，并清除失败记录；成功登录也会清零此前未达上限的失败次数")
    void unlocksAfterExpiryAndSuccessResetsCounter() throws Exception {
        userService.register("alice", "Secret#12345", "爱丽丝", null);
        badLogin("alice");
        badLogin("alice");
        mvc.perform(login("alice", "Secret#12345")).andExpect(status().isOk());
        assertThat(failures("alice")).isNull();

        badLogin("alice");
        badLogin("alice");
        badLogin("alice");
        assertThat(throttleService.isLocked("alice")).isTrue();
        jdbc.update("update login_attempts set locked_until = now() - interval '1 second' where username = 'alice'");
        assertThat(throttleService.isLocked("alice")).isFalse();
        mvc.perform(login("alice", "Secret#12345")).andExpect(status().isOk());
        assertThat(failures("alice")).isNull();
    }

    @Test
    @DisplayName("对不存在的用户名同样节流，且响应与存在的账号一致，无法通过锁定行为探测账号是否存在")
    void unknownUsernamesAreThrottledIdentically() throws Exception {
        userService.register("real_user", "Secret#12345", "真用户", null);
        for (int i = 0; i < 3; i++) {
            badLogin("ghost_user");
            badLogin("real_user");
        }
        var ghost = mvc.perform(login("ghost_user", "x")).andReturn().getResponse();
        var real = mvc.perform(login("real_user", "x")).andReturn().getResponse();
        assertThat(ghost.getStatus()).isEqualTo(429).isEqualTo(real.getStatus());
        assertThat(ghost.getContentAsString()).isEqualTo(real.getContentAsString());
    }

    @Test
    @DisplayName("锁定期内继续尝试不会延长锁定(防止攻击者把受害者永久锁住)")
    void lockDoesNotExtendWhileLocked() throws Exception {
        userService.register("bob_01", "Secret#12345", "鲍勃", null);
        for (int i = 0; i < 3; i++) badLogin("bob_01");
        var before = jdbc.queryForObject("select locked_until from login_attempts where username = 'bob_01'", java.sql.Timestamp.class);
        for (int i = 0; i < 5; i++) {
            mvc.perform(login("bob_01", "wrong")).andExpect(status().isTooManyRequests());
        }
        throttleService.recordFailure("bob_01"); // 绕过过滤器直接记录，也不应延长
        var after = jdbc.queryForObject("select locked_until from login_attempts where username = 'bob_01'", java.sql.Timestamp.class);
        assertThat(after).isEqualTo(before);
    }

    @Test
    @DisplayName("并发失败不丢计数：10 个并发的错误登录对同一用户名累加，结果触发锁定且计数不为负或错乱")
    void concurrentFailuresAreSerialized() throws Exception {
        userService.register("racer", "Secret#12345", "竞速", null);
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch go = new CountDownLatch(1);
        try {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 10; i++) {
                futures.add(pool.submit(() -> {
                    go.await();
                    throttleService.recordFailure("racer");
                    return null;
                }));
            }
            go.countDown();
            for (var f : futures) f.get(20, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(throttleService.isLocked("racer")).isTrue();
        // 10 次失败、上限 3：第 3 次锁定并清零，之后在锁定期内不再累加 => 计数为 0
        assertThat(failures("racer")).isZero();
    }

    @Test
    @DisplayName("被禁用账号的登录失败不计入节流(禁用有独立提示)")
    void disabledAccountIsNotCountedAsBadCredentials() throws Exception {
        User u = userService.register("frank", "Secret#12345", "弗兰克", null);
        userService.setEnabled(u.getId(), false);
        for (int i = 0; i < 5; i++) {
            mvc.perform(login("frank", "Secret#12345")).andExpect(status().isForbidden());
        }
        assertThat(failures("frank")).isNull();
    }

    @Test
    @DisplayName("后端响应头：禁止一切脚本与嵌入的内容安全策略、不可被框架嵌入、禁止嗅探；API 响应是 JSON 而不是 HTML")
    void securityHeadersAndJsonOnly() throws Exception {
        for (String path : new String[] {"/api/items", "/api/categories", "/api/csrf"}) {
            mvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith("application/json"))
                    .andExpect(header().string("Content-Security-Policy", containsString("default-src 'none'")))
                    .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                    .andExpect(header().string("X-Frame-Options", "DENY"))
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(header().string("Referrer-Policy", "same-origin"));
        }
    }

    @Test
    @DisplayName("业务错误是 JSON {message}，状态码 409；未登录访问不存在的路径先得 401，不暴露哪些路径存在")
    void errorsAreJson() throws Exception {
        User u = userService.register("zed_01", "Secret#12345", "泽德", null);
        mvc.perform(post("/api/items/999999/favorite").with(csrf()).with(user(new AppUserDetails(u))))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.message").value("商品不存在"));
        mvc.perform(get("/api/nonexistent")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("健康检查无需登录，只返回整体状态，不暴露数据库等细节；其他运维端点不开放")
    void healthIsPublicAndMinimal() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"status\":\"UP\"")))
                .andExpect(content().string(not(containsString("jdbc"))))
                .andExpect(content().string(not(containsString("PostgreSQL"))));
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/beans")).andExpect(status().isUnauthorized());
    }
}
