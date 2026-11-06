package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** 前端的登录流程：取 CSRF 令牌 -> 登录(JSON) -> 带会话和令牌访问接口。这里不借助 csrf() 辅助器，走真实的令牌往返。 */
class ApiLoginTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;

    private String tokenOf(MockHttpSession session) throws Exception {
        MvcResult r = mvc.perform(get("/api/csrf").session(session)).andExpect(status().isOk()).andReturn();
        return r.getResponse().getContentAsString().replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");
    }

    @Test
    @DisplayName("完整流程：未登录取令牌 -> 登录返回 200 JSON -> 同一会话访问 /api/admin/dashboard 成功")
    void adminCanLoginAndReadDashboard() throws Exception {
        newAdmin("root");
        MockHttpSession session = new MockHttpSession();
        String token = tokenOf(session);

        MvcResult login = mvc.perform(post("/api/auth/login").session(session)
                        .param("username", "root").param("password", "Adm1n!root").param("_csrf", token))
                .andExpect(status().isOk()).andExpect(content().json("{\"result\":\"ok\"}")).andReturn();
        MockHttpSession loggedIn = (MockHttpSession) login.getRequest().getSession(false);

        mvc.perform(get("/api/admin/dashboard").session(loggedIn)).andExpect(status().isOk()).andExpect(jsonPath("$.kpi").exists());
    }

    @Test
    @DisplayName("写请求通过请求头 X-CSRF-TOKEN 携带令牌即可，不带令牌 403")
    void writeRequestsAcceptCsrfHeader() throws Exception {
        newUser("writer");
        MockHttpSession session = new MockHttpSession();
        String token = tokenOf(session);
        MvcResult login = mvc.perform(post("/api/auth/login").session(session)
                        .param("username", "writer").param("password", "Passw0rd!writer").param("_csrf", token))
                .andExpect(status().isOk()).andReturn();
        MockHttpSession s = (MockHttpSession) login.getRequest().getSession(false);
        String fresh = tokenOf(s); // 登录后会话换了，令牌也要重取

        mvc.perform(post("/api/items/999/favorite").session(s)).andExpect(status().isForbidden());
        mvc.perform(post("/api/items/999/favorite").session(s).header("X-CSRF-TOKEN", fresh)).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("登录失败 401 JSON；被禁用 403 JSON；缺少 CSRF 令牌 403")
    void failuresReturnStatusCodes() throws Exception {
        newUser("bob_01");
        var u = userRepo.findByUsername("bob_01").orElseThrow();
        MockHttpSession session = new MockHttpSession();
        String token = tokenOf(session);

        mvc.perform(post("/api/auth/login").session(session)
                        .param("username", "bob_01").param("password", "wrong").param("_csrf", token))
                .andExpect(status().isUnauthorized()).andExpect(content().json("{\"result\":\"error\"}"));

        userService.setEnabled(u.getId(), false);
        mvc.perform(post("/api/auth/login").session(session)
                        .param("username", "bob_01").param("password", "Passw0rd!bob_01").param("_csrf", token))
                .andExpect(status().isForbidden()).andExpect(content().json("{\"result\":\"disabled\"}"));

        mvc.perform(post("/api/auth/login").session(session).param("username", "bob_01").param("password", "x"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("锁定后登录返回 429 JSON {result:locked}，即使密码正确")
    void lockoutIs429() throws Exception {
        newUser("lockme");
        MockHttpSession session = new MockHttpSession();
        String token = tokenOf(session);
        for (int i = 0; i < 3; i++) { // 测试配置：连续失败 3 次锁定
            mvc.perform(post("/api/auth/login").session(session)
                    .param("username", "lockme").param("password", "bad").param("_csrf", token));
        }
        mvc.perform(post("/api/auth/login").session(session)
                        .param("username", "lockme").param("password", "Passw0rd!lockme").param("_csrf", token))
                .andExpect(status().isTooManyRequests()).andExpect(content().json("{\"result\":\"locked\"}"));
    }

    @Test
    @DisplayName("令牌接口不泄露用户信息，只返回参数名、请求头名与令牌；未登录可访问")
    void csrfEndpointReturnsOnlyToken() throws Exception {
        MvcResult r = mvc.perform(get("/api/csrf")).andExpect(status().isOk()).andReturn();
        String body = r.getResponse().getContentAsString();
        assertThat(body).contains("\"parameterName\":\"_csrf\"").contains("\"headerName\":\"X-CSRF-TOKEN\"").contains("\"token\":\"");
        assertThat(body).doesNotContain("user");
    }
}
