package com.campus.market.integration;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 校园身份校验的模拟实现：只按域名白名单与学号形态判定，不做真实校验。
 *
 * <p>域名与学号规则来自需求文档的形态描述（校園郵箱、學號），不是学校真实数据：
 * 域名清单是可配置的示例值，学号规则是"8–12 位纯数字"，两者都写在这里，换成真实规则只改这一个类。
 */
final class SimulatedCampusIdentityVerifier implements CampusIdentityVerifier {

    /** 示例校园域名。真实接入时应从配置注入，不是硬编码。 */
    static final List<String> CAMPUS_DOMAINS = List.of("campus.edu.cn", "stu.campus.edu.cn", "mail.campus.edu.cn");

    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+-]+@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})$");
    private static final Pattern STUDENT_NO = Pattern.compile("^\\d{8,12}$");

    @Override
    public IdentityResult checkEmail(String email) {
        if (email == null || email.isBlank()) {
            return new IdentityResult(false, null, "邮箱为空", true);
        }
        var m = EMAIL.matcher(email.trim());
        if (!m.matches()) {
            return new IdentityResult(false, null, "不是合法邮箱格式", true);
        }
        String domain = m.group(1).toLowerCase(Locale.ROOT);
        boolean campus = CAMPUS_DOMAINS.contains(domain);
        return new IdentityResult(campus, domain,
                campus ? "域名在示例校园域名清单内" : "域名不在清单内（清单为示例值，非学校真实域名）", true);
    }

    @Override
    public IdentityResult checkStudentNo(String studentNo) {
        if (studentNo == null || studentNo.isBlank()) {
            return new IdentityResult(false, null, "学号为空", true);
        }
        boolean ok = STUDENT_NO.matcher(studentNo.trim()).matches();
        return new IdentityResult(ok, null, ok ? "8–12 位纯数字（示例规则）" : "不符合 8–12 位纯数字的示例规则", true);
    }
}
