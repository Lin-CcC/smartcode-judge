package org.dromara.test;

import org.dromara.common.core.domain.dto.DeptDTO;
import org.dromara.scj.stats.support.DeptScope;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
class DeptScopeTest {

    private static DeptDTO dept(Long id, Long parentId) {
        DeptDTO dto = new DeptDTO();
        dto.setDeptId(id);
        dto.setParentId(parentId);
        return dto;
    }

    /** 100 根 → 101/102 → 103/104(101 下) / 105(102 下) */
    private static List<DeptDTO> tree() {
        List<DeptDTO> all = new ArrayList<>();
        all.add(dept(100L, 0L));
        all.add(dept(101L, 100L));
        all.add(dept(102L, 100L));
        all.add(dept(103L, 101L));
        all.add(dept(104L, 101L));
        all.add(dept(105L, 102L));
        return all;
    }

    @Test
    void 根部门包含全部后代() {
        Set<Long> ids = DeptScope.visibleDeptIds(100L, tree());
        assertEquals(Set.of(100L, 101L, 102L, 103L, 104L, 105L), ids);
    }

    @Test
    void 中间部门只含自己的子树() {
        assertEquals(Set.of(101L, 103L, 104L), DeptScope.visibleDeptIds(101L, tree()));
    }

    @Test
    void 叶子部门只有自己() {
        assertEquals(Set.of(104L), DeptScope.visibleDeptIds(104L, tree()));
    }

    @Test
    void 无部门归属返回空集合() {
        assertTrue(DeptScope.visibleDeptIds(null, tree()).isEmpty());
    }

    @Test
    void 部门表取不到数据时只保留自身() {
        assertEquals(Set.of(101L), DeptScope.visibleDeptIds(101L, List.of()));
        assertEquals(Set.of(101L), DeptScope.visibleDeptIds(101L, null));
    }

    @Test
    void 部门不在树中仍返回自身() {
        assertEquals(Set.of(999L), DeptScope.visibleDeptIds(999L, tree()));
    }

    @Test
    void 自引用部门不会死循环() {
        List<DeptDTO> loop = new ArrayList<>();
        loop.add(dept(200L, 200L));
        loop.add(dept(201L, 200L));
        assertEquals(Set.of(200L, 201L), DeptScope.visibleDeptIds(200L, loop));
    }
}
