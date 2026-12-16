package org.dromara.scj.common;

import org.dromara.common.core.domain.model.LoginUser;
import org.dromara.common.satoken.utils.LoginHelper;

import java.util.Set;

/**
 * 当前登录人的端内角色判定。用于"同一接口不同角色看不同数据"的少量场景（如模型可选列表）。
 */
public final class LoginRole {

    private static final Set<String> TEACHER_LIKE = Set.of("scj_teacher", "scj_org_admin", "superadmin");

    private LoginRole() {
    }

    public static boolean isStudentOnly() {
        Set<String> roles = roles();
        if (!roles.contains("scj_student")) {
            return false;
        }
        return roles.stream().noneMatch(TEACHER_LIKE::contains);
    }

    public static boolean isTeacherLike() {
        return roles().stream().anyMatch(TEACHER_LIKE::contains);
    }

    private static Set<String> roles() {
        LoginUser user = LoginHelper.getLoginUser();
        return user == null || user.getRolePermission() == null ? Set.of() : user.getRolePermission();
    }
}
