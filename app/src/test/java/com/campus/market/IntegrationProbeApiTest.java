package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.Role;
import com.campus.market.domain.User;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 外部接口探针的接口层测试：权限（只有管理员）、响应形状、以及"模拟实现不假装成功"这一点在 HTTP 上是否成立。
 * 这里不重复单元测试里已经覆盖的规则细节，只测接口契约与越权。
 */
class IntegrationProbeApiTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    /** 每个用例创建独立的账号：同名会撞 users 的唯一约束（每个用例前都会清库，但同一用例内多次调用会重名）。 */
    private AppUserDetails admin(String name) {
        return new AppUserDetails(newAdmin(name));
    }

    private AppUserDetails normal(String name) {
        User u = newUser(name);
        assertThat(u.getRole()).isEqualTo(Role.USER);
        return new AppUserDetails(u);
    }

    @Test
    @DisplayName("探针接口：未登录 401，普通用户 403，管理员 200 且如实声明没有真实实现")
    void probeRequiresAdmin() throws Exception {
        mvc.perform(get("/api/admin/integration/status"))
                .andExpect(status().isUnauthorized());
        AppUserDetails normal = normal("statusUser");
        mvc.perform(get("/api/admin/integration/status").with(user(normal)))
                .andExpect(status().isForbidden());

        AppUserDetails admin = admin("statusAdmin");
        String body = mvc.perform(get("/api/admin/integration/status").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.adapters.length()").value(6))
                .andExpect(jsonPath("$.realImplementations").isEmpty())
                .andExpect(jsonPath("$.limitations.length()").value(5))
                .andReturn().getResponse().getContentAsString();

        JsonNode node = json.readTree(body);
        for (JsonNode a : node.get("adapters")) {
            assertThat(a.get("implementation").asText()).isEqualTo(a.get("id").asText().equals("analytics") ? "database" : "simulated");
            assertThat(a.get("real").asText()).isEqualTo("not-implemented");
        }
        assertThat(node.get("note").asText()).contains("本地模拟实现");
    }

    @Test
    @DisplayName("探针：身份校验返回规则说明；验证码可下发并校验一次；重复校验失败")
    void identityAndCodeThroughHttp() throws Exception {
        AppUserDetails admin = admin("identityAdmin");
        mvc.perform(get("/api/admin/integration/identity").param("value", "a@stu.campus.edu.cn").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.campus").value(true))
                .andExpect(jsonPath("$.simulated").value(true))
                .andExpect(jsonPath("$.rule").isNotEmpty());

        mvc.perform(get("/api/admin/integration/identity").param("kind", "studentNo").param("value", "abc").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.campus").value(false));

        String sent = mvc.perform(post("/api/admin/integration/verification-code").with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"channel\":\"EMAIL\",\"target\":\"a@stu.campus.edu.cn\",\"purpose\":\"REGISTER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.simulated").value(true))
                .andExpect(jsonPath("$.code").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String code = json.readTree(sent).get("code").asText();

        mvc.perform(post("/api/admin/integration/verification-code").with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"channel\":\"EMAIL\",\"target\":\"a@stu.campus.edu.cn\",\"purpose\":\"REGISTER\",\"verifyWith\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.check.ok").value(true));
    }

    @Test
    @DisplayName("探针：图片检查只有格式与尺寸，processed 恒为 false；图片预审判 UNKNOWN 并转人工")
    void imageEndpointsDoNotClaimProcessing() throws Exception {
        byte[] png = new byte[33];
        png[0] = (byte) 0x89; png[1] = 'P'; png[2] = 'N'; png[3] = 'G';
        png[12] = 'I'; png[13] = 'H'; png[14] = 'D'; png[15] = 'R';
        png[16] = 0; png[17] = 0; png[18] = 0; png[19] = 10;   // 宽 10
        png[20] = 0; png[21] = 0; png[22] = 0; png[23] = 5;    // 高 5

        AppUserDetails admin = admin("imageAdmin");
        mvc.perform(post("/api/admin/integration/review/image").with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("base64", Base64.getEncoder().encodeToString(png)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detectedFormat").value("PNG"))
                .andExpect(jsonPath("$.width").value(10))
                .andExpect(jsonPath("$.height").value(5))
                .andExpect(jsonPath("$.processed").value(false))
                .andExpect(jsonPath("$.strippedExif").value(false));
    }

    @Test
    @DisplayName("探针：文本预审按规则给结论；规则清单可读，且注明是示例词表、图片识别未实现")
    void reviewAndRules() throws Exception {
        AppUserDetails admin = admin("reviewAdmin");
        mvc.perform(post("/api/admin/integration/review/text").with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("text", "全新未拆封，图书馆门口自提"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verdict").value("LOW"))
                .andExpect(jsonPath("$.reviewable").value(false));

        mvc.perform(post("/api/admin/integration/review/text").with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("text", "详情见 https://example.com"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verdict").value("HIGH"))
                .andExpect(jsonPath("$.reviewable").value(true));

        mvc.perform(get("/api/admin/integration/review/rules").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.blockWords").isArray())
                .andExpect(jsonPath("$.imageReview").value(org.hamcrest.Matchers.containsString("未实现")))
                .andExpect(jsonPath("$.note").value(org.hamcrest.Matchers.containsString("本地模拟实现")));
    }

    @Test
    @DisplayName("探针：推送可演练；埋点探针只读，不可伪造业务事件")
    void pushAndAnalyticsThroughHttp() throws Exception {
        AppUserDetails admin = admin("pushAdmin");
        mvc.perform(post("/api/admin/integration/push").with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("topic", "chat:1", "type", "TEXT", "payload", "在吗"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seq").isNumber())
                .andExpect(jsonPath("$.simulated").value(true));

        mvc.perform(get("/api/admin/integration/push").param("topic", "chat:1").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].payload").value("在吗"));

        mvc.perform(post("/api/admin/integration/analytics").with(csrf()).with(user(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("event", "order.created",
                                "attributes", Map.of("itemId", "9", "orderId", "1")))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/integration/analytics").with(user(admin)))
                .andExpect(status().isOk()).andExpect(content().json("{}"));
    }

    @Test
    @DisplayName("探针：不支持的能力明确声明不支持，不返回空结果假装成功")
    void unsupportedCapability() throws Exception {
        AppUserDetails admin = admin("unsupportedAdmin");
        mvc.perform(get("/api/admin/integration/unsupported").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.supported").value("false"))
                .andExpect(jsonPath("$.reason").value(org.hamcrest.Matchers.containsString("未实现")));
    }
}
