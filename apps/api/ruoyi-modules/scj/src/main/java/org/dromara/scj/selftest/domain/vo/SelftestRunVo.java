package org.dromara.scj.selftest.domain.vo;

import lombok.Data;

import java.util.Date;
import java.util.List;

/** 一次自测的完整结果。 */
@Data
public class SelftestRunVo {

    private Long id;
    private Long problemId;
    /** teacher|student */
    private String actorRole;
    /** sample|all */
    private String caseScope;
    private String language;
    /** queued|running|finished|failed */
    private String status;
    private String verdict;
    private String compileOutput;
    private String failReason;
    private Integer caseTotal;
    private Date createTime;
    private Date finishAt;
    private List<SelftestCaseVo> cases;
}
