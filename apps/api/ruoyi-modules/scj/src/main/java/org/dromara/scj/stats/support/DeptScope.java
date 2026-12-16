package org.dromara.scj.stats.support;

import org.dromara.common.core.domain.dto.DeptDTO;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 院系可见范围：返回给定部门自身及其全部下级部门 id。
 *
 * <p>框架的 {@code DeptDTO} 不带 {@code ancestors}，因此在这里按父子关系展开；
 * 用 while 收敛而不是递归，既避免深树栈溢出，也让自引用/环在数据异常时能停下。
 */
public final class DeptScope {

    private DeptScope() {
    }

    public static Set<Long> visibleDeptIds(Long userDeptId, Collection<DeptDTO> all) {
        if (userDeptId == null) {
            return Set.of();
        }
        Set<Long> visible = new LinkedHashSet<>();
        visible.add(userDeptId);
        if (all == null || all.isEmpty()) {
            return visible;
        }
        boolean grew = true;
        while (grew) {
            grew = false;
            for (DeptDTO dept : all) {
                if (dept == null || dept.getDeptId() == null) {
                    continue;
                }
                if (visible.contains(dept.getDeptId())) {
                    continue;
                }
                if (dept.getParentId() != null && visible.contains(dept.getParentId())) {
                    visible.add(dept.getDeptId());
                    grew = true;
                }
            }
        }
        return visible;
    }

    /** 便于日志与断言：稳定的部门 id 列表。 */
    public static List<Long> sortedIds(Set<Long> ids) {
        return ids.stream().filter(Objects::nonNull).sorted().toList();
    }
}
