package org.dromara.scj.register.domain.bo;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * 教师注册申请入参。校验只做格式类检查，唯一性与到期判定在服务层。
 */
@Data
public class ApplyBo implements Serializable {

    @NotBlank(message = "登录名不能为空")
    @Size(max = 30, message = "登录名最长 30 位")
    @Pattern(regexp = "^[A-Za-z][A-Za-z0-9_]{3,29}$", message = "登录名以字母开头，只含字母数字下划线")
    private String userName;

    @NotBlank(message = "姓名不能为空")
    @Size(max = 30, message = "姓名最长 30 位")
    private String nickName;

    @NotBlank(message = "工号不能为空")
    @Size(max = 32, message = "工号最长 32 位")
    private String staffNo;

    @Size(max = 20, message = "手机号最长 20 位")
    private String phonenumber;

    @Email(message = "邮箱格式不正确")
    @Size(max = 64, message = "邮箱最长 64 位")
    private String email;

    private Long deptId;

    @Size(max = 120, message = "职称/授课课程最长 120 位")
    private String titleInfo;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 30, message = "密码长度 6-30 位")
    private String password;

    @Size(max = 32, message = "邀请码最长 32 位")
    private String inviteCode;

    @NotBlank(message = "验证码不能为空")
    private String code;

    @NotBlank(message = "验证码标识不能为空")
    private String uuid;
}
