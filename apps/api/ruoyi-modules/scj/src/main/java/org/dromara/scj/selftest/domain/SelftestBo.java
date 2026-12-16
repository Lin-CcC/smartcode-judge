package org.dromara.scj.selftest.domain;

import lombok.Data;

/**
 * 自测入参。
 *
 * <p>{@code sourceCode} 允许为空，空则取该语言的参考解——教师改完用例想复验时不必重新粘一遍代码。
 * 用例范围不在此处可指定：教师侧恒为全部用例，学生侧走另一条只跑样例的通道。
 */
@Data
public class SelftestBo {

    private String language;

    private String sourceCode;
}
