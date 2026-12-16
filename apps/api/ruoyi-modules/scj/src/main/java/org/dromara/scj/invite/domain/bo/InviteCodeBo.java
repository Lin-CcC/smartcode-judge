package org.dromara.scj.invite.domain.bo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.Date;

@Data
public class InviteCodeBo implements Serializable {

    private Long id;

    /** 留空由服务端生成 */
    @Size(max = 32, message = "邀请码最长 32 位")
    @Pattern(regexp = "^$|^[A-Za-z0-9_\\-]{4,32}$", message = "邀请码只含字母数字下划线横杠")
    private String code;

    @Pattern(regexp = "^$|^scj_(teacher|student|org_admin)$", message = "角色只能是 scj_teacher/scj_student/scj_org_admin")
    private String roleKey;

    private Long deptId;

    /** 0 表示不限次数 */
    @Min(value = 0, message = "最大使用次数不能为负")
    private Integer maxUses;

    private Date validUntil;

    @Size(max = 255, message = "备注最长 255 位")
    private String remark;
}
