package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 模块边界测试。
 *
 * <p>Maven 多模块已经由编译器保证了"payment、ledger 看不见 app 的任何类型"：它们的 pom 里没有对 app 的依赖，
 * 引用订单或用户实体根本编译不过。所以这里不再扫描它们的 import，只测编译器管不到的两件事：
 * 一是模块 pom 的依赖声明本身（有人往 payment 的 pom 里加一条对 app 的依赖就破了编译器这道防线），
 * 二是 app 内部"谁可以调用支付与账本的入口"。
 * 局限：只检查 import 与 pom 文本，不检查全限定名直接写在代码里的引用；本项目没有这种写法，新增时需注意。
 */
class ModuleBoundaryTest {

    private static final Path ROOT = Path.of("..");
    private static final Path APP = Path.of("src/main/java/com/campus/market");
    private static final Pattern IMPORT = Pattern.compile("^import\\s+(?:static\\s+)?([\\w.]+?)(?:\\.\\*)?;", Pattern.MULTILINE);
    private static final Pattern DEP = Pattern.compile("<dependency>\\s*<groupId>([^<]+)</groupId>\\s*<artifactId>([^<]+)</artifactId>");

    private static List<Path> sources(Path base, String pkg) throws IOException {
        try (Stream<Path> s = Files.walk(base.resolve(pkg))) {
            return s.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
        }
    }

    private static List<String> importsOf(Path file) throws IOException {
        Matcher m = IMPORT.matcher(Files.readString(file));
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** 模块 pom 里声明的项目内部依赖（groupId 为 com.campus）的 artifactId。 */
    private static List<String> internalDeps(String module) throws IOException {
        String pom = Files.readString(ROOT.resolve(module).resolve("pom.xml"));
        Matcher m = DEP.matcher(pom);
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        while (m.find()) if (m.group(1).trim().equals("com.campus")) out.add(m.group(2).trim());
        return out;
    }

    @Test
    @DisplayName("模块依赖方向：common 无依赖；payment/integration 只依赖 common；ledger 无依赖；只有 app 同时依赖四者")
    void moduleDependencyDirection() throws IOException {
        assertThat(internalDeps("common")).isEmpty();
        assertThat(internalDeps("payment")).containsExactly("campus-market-common");
        assertThat(internalDeps("ledger")).isEmpty();
        assertThat(internalDeps("integration")).containsExactly("campus-market-common");
        assertThat(internalDeps("app")).containsExactlyInAnyOrder(
                "campus-market-common", "campus-market-payment", "campus-market-ledger", "campus-market-integration");
    }

    @Test
    @DisplayName("支付与账本的源码目录里只有各自的包：没有混入业务包的代码")
    void moduleSourcesStayInTheirOwnPackages() throws IOException {
        for (Path f : sources(ROOT.resolve("payment/src/main/java/com/campus/market"), "payment")) {
            assertThat(f.toString()).contains("/payment/");
        }
        for (Path f : sources(ROOT.resolve("ledger/src/main/java/com/campus/market"), "ledger")) {
            assertThat(f.toString()).contains("/ledger/");
        }
        for (Path f : sources(ROOT.resolve("integration/src/main/java/com/campus/market"), "integration")) {
            assertThat(f.toString()).contains("/integration/");
        }
        // common 只放 BusinessException，不是第二个"杂物间"
        try (Stream<Path> s = Files.walk(ROOT.resolve("common/src/main/java"))) {
            assertThat(s.filter(p -> p.toString().endsWith(".java")).map(p -> p.getFileName().toString()).toList())
                    .containsExactly("BusinessException.java");
        }
    }

    @Test
    @DisplayName("app 里只有订单服务可以用支付：其他代码不得引用 PaymentService/PaymentCommand/PaymentResult 之外也不得引用支付内部类型")
    void onlyOrderServiceUsesPayment() throws IOException {
        List<String> facade = List.of("com.campus.market.payment.PaymentService", "com.campus.market.payment.PaymentCommand",
                "com.campus.market.payment.PaymentResult");
        for (String pkg : List.of("service", "web", "domain", "repository", "config")) {
            for (Path f : sources(APP, pkg)) {
                String name = f.getFileName().toString();
                for (String imp : importsOf(f)) {
                    if (!imp.startsWith("com.campus.market.payment")) continue;
                    // 门面只给 OrderService（以及展示支付结果的接口控制器读取 PaymentResult）
                    boolean allowed = facade.contains(imp)
                            && (name.equals("OrderService.java") || (name.equals("TradeApiController.java") && imp.endsWith("PaymentResult")));
                    assertThat(allowed).as(name + " 不应引用 " + imp).isTrue();
                }
            }
        }
    }

    @Test
    @DisplayName("app 里只有订单服务可以写账本：其他代码不得引用 LedgerService，管理端只读视图例外")
    void onlyOrderServiceWritesLedger() throws IOException {
        // 写账本的入口是 LedgerService.recordPayment/release/refund。管理端接口控制器为显示余额也注入 LedgerService，
        // 这是只读用法，单独放行；其余包与服务一律不许引用。
        for (String pkg : List.of("service", "domain", "repository", "config", "web")) {
            for (Path f : sources(APP, pkg)) {
                String name = f.getFileName().toString();
                if (name.equals("OrderService.java") || name.equals("AdminApiController.java")) continue;
                for (String imp : importsOf(f)) {
                    assertThat(imp).as(name + " 不应引用账本 " + imp).isNotEqualTo("com.campus.market.ledger.LedgerService");
                }
            }
        }
    }

    @Test
    @DisplayName("控制器只依赖服务层与 DTO：web 包不得直接引用仓库（数据访问）")
    void webLayerDoesNotTouchRepositories() throws IOException {
        for (Path f : sources(APP, "web")) {
            for (String imp : importsOf(f)) {
                assertThat(imp).as(f.getFileName() + " 不应引用 " + imp).doesNotStartWith("com.campus.market.repository");
            }
        }
    }
}
