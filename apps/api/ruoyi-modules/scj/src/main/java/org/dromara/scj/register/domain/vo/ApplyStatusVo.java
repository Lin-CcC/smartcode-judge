package org.dromara.scj.register.domain.vo;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;

/**
 * 申请进度只回状态与审核结论，不回返密码哈希、IP、UA 等内部字段。
 */
@Data
public class ApplyStatusVo implements Serializable {

    private String applyNo;

    private String status;

    private String nickName;

    private Date reviewTime;

    /** 仅 rejected 时非空 */
    private String reviewNote;

    private Boolean activated;
}
