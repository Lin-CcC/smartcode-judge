package org.dromara.scj.student.domain.bo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

@Data
public class StudentImportBo implements Serializable {

    @NotNull(message = "班级不能为空")
    private Long classId;

    @NotEmpty(message = "至少一名学生")
    private List<@Valid Row> students;

    @Data
    public static class Row implements Serializable {

        @NotBlank(message = "学号不能为空")
        @Size(max = 30, message = "学号最长 30 位")
        private String userName;

        @NotBlank(message = "姓名不能为空")
        @Size(max = 30, message = "姓名最长 30 位")
        private String nickName;

        /** 留空则用系统初始密码 */
        @Size(min = 6, max = 30, message = "密码长度 6-30 位")
        private String password;
    }
}
