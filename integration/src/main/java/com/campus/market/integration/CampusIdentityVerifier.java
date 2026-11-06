package com.campus.market.integration;

import java.util.List;

/**
 * 校园身份校验（需求文档 1.3、4.1、8.5：通过校园邮箱或学号验证在校身份，是聊天与下单的前置门槛）。
 *
 * <p>真实实现需要学校提供邮箱域名白名单或学号校验接口——文档第 12 节自己也写明"取決於學校能否提供"。
 * 本项目的模拟实现按域名与学号规则的<b>形态</b>给出判定，不做任何真实校验。
 */
public interface CampusIdentityVerifier {

    /** 校验结果。{@code simulated} 恒为 true；{@code rule} 说明是命中哪条规则得出的结论。 */
    record IdentityResult(boolean campus, String matchedDomain, String rule, boolean simulated) {}

    /** 判断一个邮箱是否属于校园域名。 */
    IdentityResult checkEmail(String email);

    /** 判断一个学号是否符合在校生编号规则（长度、前缀、是否纯数字）。 */
    IdentityResult checkStudentNo(String studentNo);
}
