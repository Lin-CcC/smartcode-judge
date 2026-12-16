package org.dromara.scj.common;

import org.dromara.common.core.exception.ServiceException;

/**
 * 源码长度上限的唯一出处：提交、运行样例、教师自测都卡这一条线，
 * 否则会出现"能提交不能自测"这种只在边界上才暴露的错位。
 */
public final class CodeSize {

    public static final int MAX_SOURCE_BYTES = 64 * 1024;

    private CodeSize() {
    }

    /**
     * 刻意保留既有的无字符集 {@code getBytes()}：与提交路径逐字节同行为。
     * 统一字符集会改变 CJK 源码的实际宽度上限（GBK 2 字节 / UTF-8 3 字节），另批处理。
     */
    public static void requireWithin(String sourceCode) {
        if (sourceCode.getBytes().length > MAX_SOURCE_BYTES) {
            throw new ServiceException("代码超过 64KB 限制");
        }
    }
}
