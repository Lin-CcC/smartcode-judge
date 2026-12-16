package org.dromara.test;

import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.PortalResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("dev")
@DisplayName("三端骨架：角色到端的映射")
public class PortalResolverTest {

    @Test
    @DisplayName("学生角色只得到学习中心端")
    public void studentOnly() {
        assertEquals(Set.of(Portal.STUDENT), PortalResolver.allowed(List.of(PortalResolver.STUDENT)));
    }

    @Test
    @DisplayName("平台超管可同时进管理端与教师端")
    public void superAdminCoversTeacher() {
        assertEquals(Set.of(Portal.ADMIN, Portal.TEACHER), PortalResolver.allowed(List.of(PortalResolver.SUPER_ADMIN)));
    }

    @Test
    @DisplayName("院系管理员只有管理端，不含教师端")
    public void orgAdminIsAdminOnly() {
        assertEquals(Set.of(Portal.ADMIN), PortalResolver.allowed(List.of(PortalResolver.ORG_ADMIN)));
    }

    @Test
    @DisplayName("教师兼院系管理员得到两端")
    public void teacherAndOrgAdmin() {
        assertEquals(Set.of(Portal.TEACHER, Portal.ADMIN),
            PortalResolver.allowed(List.of(PortalResolver.TEACHER, PortalResolver.ORG_ADMIN)));
    }

    @Test
    @DisplayName("未知角色、空集合与 null 都不给任何端")
    public void unknownOrEmpty() {
        assertTrue(PortalResolver.allowed(List.of("test1")).isEmpty(), "框架演示角色不应得到端");
        assertTrue(PortalResolver.allowed(List.of()).isEmpty());
        assertTrue(PortalResolver.allowed(null).isEmpty());
    }

    @Test
    @DisplayName("默认端按 ADMIN > TEACHER > STUDENT")
    public void defaultOrdering() {
        assertEquals(Portal.ADMIN, PortalResolver.first(PortalResolver.allowed(
            List.of(PortalResolver.STUDENT, PortalResolver.TEACHER, PortalResolver.ORG_ADMIN))));
        assertEquals(Portal.TEACHER, PortalResolver.first(PortalResolver.allowed(
            List.of(PortalResolver.STUDENT, PortalResolver.TEACHER))));
        assertEquals(Portal.STUDENT, PortalResolver.first(PortalResolver.allowed(
            List.of(PortalResolver.STUDENT))));
        assertNull(PortalResolver.first(Set.of()));
    }

    @Test
    @DisplayName("/scj/portal/my 返回的端键：小写、按 ADMIN > TEACHER > STUDENT 排序")
    public void portalKeysAreOrderedLowercase() {
        assertEquals(List.of("admin", "teacher"), PortalResolver.keys(
            PortalResolver.allowed(List.of(PortalResolver.TEACHER, PortalResolver.SUPER_ADMIN))));
        assertEquals(List.of("teacher", "student"), PortalResolver.keys(
            PortalResolver.allowed(List.of(PortalResolver.STUDENT, PortalResolver.TEACHER))));
        assertEquals(List.of("student"), PortalResolver.keys(
            PortalResolver.allowed(List.of(PortalResolver.STUDENT))));
        assertEquals(List.of(), PortalResolver.keys(PortalResolver.allowed(null)));
        assertEquals(List.of(), PortalResolver.keys(Set.of()));
    }
}
