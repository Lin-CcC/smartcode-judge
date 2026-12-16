package org.dromara.scj.review.domain.bo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 批量审核入参。驳回理由是否必填由服务层按 action 判定，
 * 这里不把 note 设成全局必填，否则没法复用同一 DTO 做批量通过。
 */
@Data
public class ReviewBo implements Serializable {

    @NotEmpty(message = "请选择申请单")
    private List<Long> ids;

    /** approve / reject */
    @NotBlank(message = "动作不能为空")
    private String action;

    private String note;
}
