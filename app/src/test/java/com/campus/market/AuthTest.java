package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

class AuthTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder encoder;

    private String register(String username, String password, String nickname) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\",\"nickname\":\"" + nickname + "\"}";
    }

    @Test
    @DisplayName("密码以 BCrypt 哈希存储，不保存明文，且同一密码两次哈希不同(加盐)")
    void passwordIsStoredAsBcrypt() {
        User u = userService.register("alice", "Secret#12345", "爱丽丝", null);
        String hash = jdbc.queryForObject("select password_hash from users where id = ?", String.class, u.getId());
        assertThat(hash).startsWith("$2").isNotEqualTo("Secret#12345").doesNotContain("Secret#12345");
        assertThat(encoder.matches("Secret#12345", hash)).isTrue();
        assertThat(encoder.matches("wrong-password", hash)).isFalse();
        assertThat(encoder.encode("Secret#12345")).isNotEqualTo(hash);
    }

    @Test
    @DisplayName("注册(201，响应不含密码)后可登录；登录后 /api/auth/me 返回本人；错误密码 401")
    void registerThenLoginThenMe() throws Exception {
        mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(register("bob_01", "Secret#12345", "鲍勃")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("bob_01"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        MockHttpSession session = new MockHttpSession();
        mvc.perform(post("/api/auth/login").session(session).with(csrf()).param("username", "bob_01").param("password", "bad-password"))
                .andExpect(status().isUnauthorized()).andExpect(content().json("{\"result\":\"error\"}"));

        MvcResult ok = mvc.perform(post("/api/auth/login").session(session).with(csrf()).param("username", "bob_01").param("password", "Secret#12345"))
                .andExpect(status().isOk()).andExpect(content().json("{\"result\":\"ok\"}")).andReturn();
        MockHttpSession loggedIn = (MockHttpSession) ok.getRequest().getSession(false);

        mvc.perform(get("/api/auth/me").session(loggedIn)).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("bob_01")).andExpect(jsonPath("$.role").value("USER"));
    }

    @Test
    @DisplayName("注册校验：用户名重复 409、密码过短 400、用户名格式错误 400，且都不创建账号")
    void registerValidation() throws Exception {
        userService.register("carol", "Secret#12345", "卡罗", null);

        mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(register("carol", "Secret#12345", "x")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("用户名已被注册"));
        mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(register("erin", "123", "x")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.password").exists());
        mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(register("a b", "Secret#12345", "x")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fields.username").exists());

        assertThat(userRepo.existsByUsername("erin")).isFalse();
        assertThat(userRepo.existsByUsername("a b")).isFalse();
        assertThat(userRepo.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("被管理员禁用的账号不能登录：403 {result:disabled}")
    void disabledUserCannotLogin() throws Exception {
        User u = userService.register("frank", "Secret#12345", "弗兰克", null);
        userService.setEnabled(u.getId(), false);
        mvc.perform(post("/api/auth/login").with(csrf()).param("username", "frank").param("password", "Secret#12345"))
                .andExpect(status().isForbidden()).andExpect(content().json("{\"result\":\"disabled\"}"));
    }

    @Test
    @DisplayName("退出登录后会话失效：再访问受保护接口返回 401")
    void logoutInvalidatesSession() throws Exception {
        userService.register("gina", "Secret#12345", "吉娜", null);
        MvcResult login = mvc.perform(post("/api/auth/login").with(csrf()).param("username", "gina").param("password", "Secret#12345"))
                .andExpect(status().isOk()).andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/api/my/orders").session(session)).andExpect(status().isOk());

        mvc.perform(post("/api/auth/logout").with(csrf()).session(session)).andExpect(status().isNoContent());

        mvc.perform(get("/api/my/orders").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("管理员禁用账号后，该用户已登录的会话立即失效：下一次请求 401 {result:disabled}")
    void disablingUserKillsExistingSession() throws Exception {
        User u = userService.register("henry", "Secret#12345", "亨利", null);
        MvcResult login = mvc.perform(post("/api/auth/login").with(csrf()).param("username", "henry").param("password", "Secret#12345"))
                .andExpect(status().isOk()).andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/api/my/orders").session(session)).andExpect(status().isOk());

        userService.setEnabled(u.getId(), false);

        mvc.perform(get("/api/my/orders").session(session))
                .andExpect(status().isUnauthorized()).andExpect(content().json("{\"result\":\"disabled\"}"));
    }
}
