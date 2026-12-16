package org.dromara.scj.student.service;

import cn.hutool.crypto.digest.BCrypt;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.service.ConfigService;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.course.domain.ScjClazz;
import org.dromara.scj.course.domain.ScjCourse;
import org.dromara.scj.course.service.CourseService;
import org.dromara.scj.register.support.RegisterRules;
import org.dromara.scj.student.domain.bo.StudentImportBo;
import org.dromara.system.domain.SysRole;
import org.dromara.system.domain.bo.SysUserBo;
import org.dromara.system.mapper.SysRoleMapper;
import org.dromara.system.service.ISysUserService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 教师批量建学生号（spec §5.3）：只能落到本人任课班级，角色强制 scj_student，
 * 学号按 scj.student.username-rule 校验；逐行返回结果，单行失败不影响其他行。
 */
@Service
@RequiredArgsConstructor
public class StudentImportService {

    private static final int MAX_ROWS = 200;

    private final CourseService courseService;
    private final ISysUserService userService;
    private final SysRoleMapper roleMapper;
    private final ConfigService configService;

    public List<Map<String, Object>> importStudents(StudentImportBo bo) {
        if (bo.getStudents().size() > MAX_ROWS) {
            throw new ServiceException("单次最多导入 " + MAX_ROWS + " 名学生");
        }
        ScjClazz clazz = courseService.getClass(bo.getClassId());
        ScjCourse course = courseService.getById(clazz.getCourseId());
        if (!LoginHelper.isSuperAdmin() && (course == null
            || !LoginHelper.getUserId().equals(course.getCreateBy()))) {
            throw new ServiceException("只能为自己任课的班级导入学生");
        }
        String rule = configService.getConfigValue("scj.student.username-rule");
        Long roleId = studentRoleId();
        Long deptId = clazz.getCreateDept() == null ? LoginHelper.getDeptId() : clazz.getCreateDept();

        List<Map<String, Object>> results = new ArrayList<>(bo.getStudents().size());
        for (StudentImportBo.Row row : bo.getStudents()) {
            Map<String, Object> result = new LinkedHashMap<>(4);
            result.put("userName", row.getUserName());
            try {
                if (!RegisterRules.studentUserNameValid(row.getUserName(), rule)) {
                    throw new ServiceException("学号格式不符合规则");
                }
                if (userService.selectUserByUserName(row.getUserName()) != null) {
                    throw new ServiceException("学号已被占用");
                }
                SysUserBo user = new SysUserBo();
                user.setUserName(row.getUserName().trim());
                user.setNickName(row.getNickName().trim());
                user.setDeptId(deptId);
                user.setPassword(BCrypt.hashpw(StringUtils.isBlank(row.getPassword()) ? initPassword() : row.getPassword()));
                user.setStatus("0");
                user.setRemark("教师批量建号：" + clazz.getName());
                user.setRoleIds(new Long[]{roleId});
                userService.insertUser(user);
                if (user.getUserId() == null) {
                    throw new ServiceException("建号失败");
                }
                courseService.addMembers(clazz.getId(), List.of(user.getUserId()), "student");
                result.put("ok", true);
                result.put("userId", user.getUserId());
            } catch (ServiceException e) {
                result.put("ok", false);
                result.put("message", e.getMessage());
            }
            results.add(result);
        }
        return results;
    }

    private Long studentRoleId() {
        SysRole role = roleMapper.selectOne(Wrappers.lambdaQuery(SysRole.class)
            .eq(SysRole::getRoleKey, "scj_student"));
        if (role == null) {
            throw new ServiceException("角色不存在：scj_student");
        }
        return role.getRoleId();
    }

    private String initPassword() {
        String value = configService.getConfigValue("sys.user.initPassword");
        return StringUtils.isBlank(value) ? "123456" : value;
    }
}
