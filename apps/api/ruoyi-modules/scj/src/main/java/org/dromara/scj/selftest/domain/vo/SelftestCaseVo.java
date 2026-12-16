package org.dromara.scj.selftest.domain.vo;

import lombok.Data;

/** 自测的单个用例结果行。 */
@Data
public class SelftestCaseVo {

    private Long caseId;
    private Integer sortNo;
    /** 学生侧一律置 null：不暴露"哪些是隐藏点" */
    private String sampleFlag;
    private String verdict;
    private Integer timeMs;
    /**
     * Worker 目前恒回报 0（内存采集未实现），界面刻意不展示这一列，
     * 免得把"0 KB"当成真实读数。见进度文档 §7 风险项。
     */
    private Integer memoryKb;
    private String outputExcerpt;
}
