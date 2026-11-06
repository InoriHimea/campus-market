package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.AdminRole;
import com.campus.market.domain.User;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class AdminPermissionsTest extends AbstractIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired PlatformTransactionManager transactionManager;

    private record Route(String path, String permission) {}

    // Expectations deliberately do not call AdminRole.permissions(): a broken enum must fail this matrix.
    private static final List<Route> READ_ROUTES = List.of(
            new Route("/items/pending", "REVIEW"),
            new Route("/seller-applications", "REVIEW"),
            new Route("/moderation/queue", "REVIEW"),
            new Route("/reports", "SUPPORT"),
            new Route("/appeals", "SUPPORT"),
            new Route("/announcements", "CONFIG"),
            new Route("/meetup-points", "CONFIG"),
            new Route("/moderation/words", "REVIEW"),
            new Route("/users", "USERS"),
            new Route("/audit", "AUDIT"),
            new Route("/dashboard", "DASHBOARD"),
            new Route("/stats", "DASHBOARD"),
            new Route("/ledger", "LEDGER"),
            new Route("/integration/status", "INTEGRATION"),
            new Route("/integration/review/rules", "INTEGRATION"));

    private User admin(String name, AdminRole role) {
        User actor = newAdmin(name);
        actor.setAdminRole(role);
        return userRepo.save(actor);
    }

    private MockHttpSession login(User actor) throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf())
                        .param("username", actor.getUsername()).param("password", "Adm1n!" + actor.getUsername()))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    private MockHttpServletRequestBuilder changeRole(long id, String role) {
        return put("/api/admin/users/" + id + "/admin-role").with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"adminRole\":\"" + role + "\"}");
    }

    private long denials() {
        return jdbc.queryForObject("select count(*) from audit_logs where action='ADMIN_ACCESS_DENIED'", Long.class);
    }

    @Test
    void unknownAdminRoutesDenyEvenSuperAndAuditNoQuerySecrets() throws Exception {
        User root = newAdmin("root");
        mvc.perform(get("/api/admin/unclassified").param("secret", "must-not-log")
                .with(user(new AppUserDetails(root)))).andExpect(status().isForbidden());
        assertThat(denials()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select detail from audit_logs where action='ADMIN_ACCESS_DENIED'", String.class))
                .isEqualTo("GET /api/admin/unclassified");
    }

    @Test
    void publicRegistrationNeverAcceptsInjectedPrivileges() throws Exception {
        mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"injected\",\"password\":\"Passw0rd!injected\",\"nickname\":\"普通用户\",\"role\":\"ADMIN\",\"adminRole\":\"SUPER\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.adminRole").value("NONE"))
                .andExpect(jsonPath("$.adminPermissions").isEmpty());
        assertThat(userRepo.findByUsername("injected").orElseThrow().getAdminRole()).isEqualTo(AdminRole.NONE);
    }

    @Test
    void existingUserSessionGainsGrantedAdminPermissionsWithoutRelogin() throws Exception {
        User root = newAdmin("root");
        User ordinary = newUser("ordinary");
        MockHttpSession session = (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf())
                        .param("username", ordinary.getUsername()).param("password", "Passw0rd!ordinary"))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
        mvc.perform(get("/api/admin/items/pending").session(session)).andExpect(status().isForbidden());
        mvc.perform(changeRole(ordinary.getId(), "REVIEWER").with(user(new AppUserDetails(root))))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/items/pending").session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/admin/dashboard").session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/admin/users").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/permissions").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.adminRole").value("REVIEWER"));
    }

    @Test
    void everyReadFamilyHasAnExplicitRoleMatrix() throws Exception {
        User ordinary = newUser("ordinary");
        User reviewer = admin("reviewer", AdminRole.REVIEWER);
        User support = admin("support", AdminRole.SUPPORT);
        User root = newAdmin("root");
        for (Route route : READ_ROUTES) {
            String path = "/api/admin" + route.path();
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).with(user(new AppUserDetails(ordinary)))).andExpect(status().isForbidden());
            for (User actor : List.of(reviewer, support, root)) {
                boolean allowed = actor == root
                        || actor == reviewer && Set.of("REVIEW", "DASHBOARD").contains(route.permission())
                        || actor == support && Set.of("SUPPORT", "DASHBOARD").contains(route.permission());
                int actual = mvc.perform(get(path).with(user(new AppUserDetails(actor))))
                        .andReturn().getResponse().getStatus();
                assertThat(actual).as("%s accessing %s", actor.getAdminRole(), path).isEqualTo(allowed ? 200 : 403);
            }
        }
    }

    @Test
    void permissionsPayloadListsExactlyTheAssignedCapabilities() throws Exception {
        for (AdminRole role : List.of(AdminRole.REVIEWER, AdminRole.SUPPORT, AdminRole.SUPER)) {
            User actor = admin("role_" + role.name().toLowerCase(), role);
            String[] expected = switch (role) {
                case REVIEWER -> new String[] {"REVIEW", "DASHBOARD"};
                case SUPPORT -> new String[] {"SUPPORT", "DASHBOARD"};
                default -> new String[] {"REVIEW", "SUPPORT", "CONFIG", "USERS", "AUDIT", "DASHBOARD", "LEDGER", "INTEGRATION", "ROLE_MANAGE"};
            };
            mvc.perform(get("/api/admin/permissions").with(user(new AppUserDetails(actor))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.adminRole").value(role.name()))
                    .andExpect(jsonPath("$.permissions", org.hamcrest.Matchers.containsInAnyOrder(expected)));
        }
        mvc.perform(get("/api/admin/permissions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/permissions").with(user(new AppUserDetails(newUser("normal")))))
                .andExpect(status().isForbidden());
    }

    @Test
    void roleManagementAndConfigurationWritesRequireTheirOwnCapabilities() throws Exception {
        User target = newUser("target");
        for (User actor : List.of(newUser("normal"), admin("reviewer", AdminRole.REVIEWER), admin("support", AdminRole.SUPPORT))) {
            mvc.perform(changeRole(target.getId(), "SUPER").with(user(new AppUserDetails(actor))))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/categories").with(csrf()).with(user(new AppUserDetails(actor)))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"禁止分类\"}"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(changeRole(target.getId(), "SUPER")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/categories").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"禁止分类\"}")).andExpect(status().isUnauthorized());
        assertThat(userRepo.findById(target.getId()).orElseThrow().getAdminRole()).isEqualTo(AdminRole.NONE);
        assertThat(categoryRepo.count()).isZero();
        User root = newAdmin("root");
        mvc.perform(changeRole(target.getId(), "REVIEWER").with(user(new AppUserDetails(root))))
                .andExpect(status().isOk());
        mvc.perform(post("/api/admin/categories").with(csrf()).with(user(new AppUserDetails(root)))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"授权分类\"}"))
                .andExpect(status().isCreated());
        assertThat(userRepo.findById(target.getId()).orElseThrow().getAdminRole()).isEqualTo(AdminRole.REVIEWER);
        assertThat(categoryRepo.count()).isEqualTo(1);
    }

    @Test
    void existingSessionLosesPrivilegesImmediatelyAfterDowngrade() throws Exception {
        User root = newAdmin("root");
        User target = newAdmin("target");
        MockHttpSession session = login(target);
        mvc.perform(get("/api/admin/users").session(session)).andExpect(status().isOk());
        mvc.perform(changeRole(target.getId(), "REVIEWER").with(user(new AppUserDetails(root))))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/users").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/items/pending").session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/admin/permissions").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.adminRole").value("REVIEWER"));
        mvc.perform(changeRole(target.getId(), "NONE").with(user(new AppUserDetails(root))))
                .andExpect(status().isOk());
        mvc.perform(get("/api/admin/items/pending").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/dashboard").session(session)).andExpect(status().isForbidden());
    }

    @Test
    void deniedRequestIsAuditedOnceAndSurvivesOuterTransactionRollback() {
        User reviewer = admin("reviewer", AdminRole.REVIEWER);
        long before = denials();
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            try {
                mvc.perform(post("/api/admin/categories").with(csrf()).with(user(new AppUserDetails(reviewer)))
                                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"不得创建\"}"))
                        .andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            tx.setRollbackOnly();
        });
        assertThat(denials()).isEqualTo(before + 1);
        assertThat(categoryRepo.count()).isZero();
        var row = jdbc.queryForMap("select operator_id, operator_name from audit_logs where action='ADMIN_ACCESS_DENIED'");
        assertThat(row.get("operator_id")).isEqualTo(reviewer.getId());
        assertThat(row.get("operator_name")).isEqualTo(reviewer.getUsername());
    }

    @Test
    void csrfFailureIsNotMisreportedOrAuditedAsPermissionDenial() throws Exception {
        User reviewer = admin("reviewer", AdminRole.REVIEWER);
        for (User actor : List.of(reviewer, newAdmin("root"))) {
            mvc.perform(post("/api/admin/categories").with(user(new AppUserDetails(actor)))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"无令牌\"}"))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        }
        assertThat(denials()).isZero();
        assertThat(categoryRepo.count()).isZero();
    }

    @Test
    void lastSuperCannotBeDemotedOrDisabledButCanTransferResponsibility() throws Exception {
        User root = newAdmin("root");
        MockHttpSession session = login(root);
        for (String role : List.of("NONE", "REVIEWER", "SUPPORT")) {
            mvc.perform(changeRole(root.getId(), role).session(session)).andExpect(status().isConflict());
        }
        mvc.perform(post("/api/admin/users/" + root.getId() + "/disable").session(session).with(csrf()))
                .andExpect(status().isConflict());
        assertThat(userRepo.findById(root.getId()).orElseThrow().getAdminRole()).isEqualTo(AdminRole.SUPER);
        assertThat(jdbc.queryForObject("select enabled from users where id=?", Boolean.class, root.getId())).isTrue();
        User successor = newUser("successor");
        mvc.perform(changeRole(successor.getId(), "SUPER").session(session)).andExpect(status().isOk());
        mvc.perform(changeRole(root.getId(), "REVIEWER").session(session)).andExpect(status().isOk());
        mvc.perform(changeRole(successor.getId(), "NONE").session(session)).andExpect(status().isForbidden());
        assertThat(userRepo.findById(successor.getId()).orElseThrow().getAdminRole()).isEqualTo(AdminRole.SUPER);
    }

    @Test
    void reviewerCanApproveItemsButOnlySupportCanReadAndResolvePrivateReports() throws Exception {
        User reviewer = admin("reviewer", AdminRole.REVIEWER);
        User support = admin("support", AdminRole.SUPPORT);
        User seller = newUser("seller");
        User reporter = newUser("reporter");
        var item = new com.campus.market.domain.Item();
        item.setSeller(seller);
        item.setCategory(newCategory("教材"));
        item.setTitle("待审核教材");
        item.setDescription("课程教材");
        item.setPrice(new java.math.BigDecimal("10"));
        item.setCondition(com.campus.market.domain.ItemCondition.GOOD);
        item = itemRepo.save(item);
        mvc.perform(post("/api/admin/items/" + item.getId() + "/approve").with(csrf())
                .with(user(new AppUserDetails(support)))).andExpect(status().isForbidden());
        assertThat(statusOf(item.getId())).isEqualTo(com.campus.market.domain.ItemStatus.PENDING);
        mvc.perform(post("/api/admin/items/" + item.getId() + "/approve").with(csrf())
                .with(user(new AppUserDetails(reviewer)))).andExpect(status().isOk());
        assertThat(statusOf(item.getId())).isEqualTo(com.campus.market.domain.ItemStatus.ON_SALE);

        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 1, 2, 3};
        mvc.perform(multipart("/api/reports")
                        .file(new org.springframework.mock.web.MockMultipartFile("evidence", "private.png", "image/png", png))
                        .param("targetType", "ITEM").param("targetId", item.getId().toString()).param("reason", "涉嫌违规请核实")
                        .with(csrf()).with(user(new AppUserDetails(reporter))))
                .andExpect(status().isCreated());
        long reportId = jdbc.queryForObject("select id from reports", Long.class);
        MockHttpSession session = login(support);
        for (String suffix : List.of("", "/evidence")) {
            mvc.perform(get("/api/reports/" + reportId + suffix).with(user(new AppUserDetails(reviewer))))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/reports/" + reportId + suffix).session(session)).andExpect(status().isOk());
        }
        String resolve = "/api/admin/reports/" + reportId + "/resolve";
        String decision = "{\"upheld\":false,\"action\":\"NONE\",\"resolution\":\"查无违规\"}";
        mvc.perform(post(resolve).with(csrf()).with(user(new AppUserDetails(reviewer)))
                .contentType(MediaType.APPLICATION_JSON).content(decision)).andExpect(status().isForbidden());
        mvc.perform(post(resolve).with(csrf()).session(session).contentType(MediaType.APPLICATION_JSON).content(decision))
                .andExpect(status().isOk());
        User root = newAdmin("root");
        mvc.perform(changeRole(support.getId(), "REVIEWER").with(user(new AppUserDetails(root))))
                .andExpect(status().isOk());
        for (String suffix : List.of("", "/evidence")) {
            mvc.perform(get("/api/reports/" + reportId + suffix).session(session)).andExpect(status().isForbidden());
            mvc.perform(get("/api/reports/" + reportId + suffix).with(user(new AppUserDetails(reporter))))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void concurrentMutualDemotionsCannotRemoveEverySuper() throws Exception {
        User first = newAdmin("first");
        User second = newAdmin("second");
        MockHttpSession firstSession = login(first);
        MockHttpSession secondSession = login(second);
        var pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            var a = pool.submit(() -> {
                ready.countDown();
                if (!go.await(10, TimeUnit.SECONDS)) throw new AssertionError("start barrier timed out");
                return mvc.perform(changeRole(second.getId(), "NONE").session(firstSession)).andReturn().getResponse().getStatus();
            });
            var b = pool.submit(() -> {
                ready.countDown();
                if (!go.await(10, TimeUnit.SECONDS)) throw new AssertionError("start barrier timed out");
                return mvc.perform(changeRole(first.getId(), "NONE").session(secondSession)).andReturn().getResponse().getStatus();
            });
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<Integer> statuses = List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
            assertThat(statuses).contains(200);
            assertThat(statuses.stream().filter(code -> code == 200).count()).isEqualTo(1);
            assertThat(statuses).allMatch(code -> code == 200 || code == 403 || code == 409);
            assertThat(jdbc.queryForObject("select count(*) from users where admin_role='SUPER' and enabled", Long.class))
                    .isEqualTo(1);
        } finally {
            go.countDown();
            pool.shutdownNow();
        }
    }
}
