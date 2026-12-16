package org.dromara.scj.portal;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 角色键 → 端 的映射。
 *
 * <p>服务端是唯一权威：前端只消费 {@code /scj/portal/my} 的返回值来决定落地端与侧栏分组，
 * 不在 TypeScript 里再抄一份映射，否则两处迟早漂移。
 */
public final class PortalResolver {

    /** 平台超管沿用框架的 superadmin —— LoginHelper.isSuperAdmin() 已对该键有特权语义，不再造第二个超管 */
    public static final String SUPER_ADMIN = "superadmin";
    public static final String ORG_ADMIN = "scj_org_admin";
    public static final String TEACHER = "scj_teacher";
    public static final String STUDENT = "scj_student";

    private PortalResolver() {
    }

    public static Set<Portal> allowed(Collection<String> roleKeys) {
        Set<Portal> portals = EnumSet.noneOf(Portal.class);
        if (roleKeys == null) {
            return portals;
        }
        for (String key : roleKeys) {
            if (key == null) {
                continue;
            }
            switch (key) {
                case SUPER_ADMIN -> {
                    portals.add(Portal.ADMIN);
                    // 超管需要进教师端排障（看题面、看提交），教师端能力一并给到
                    portals.add(Portal.TEACHER);
                }
                case ORG_ADMIN -> portals.add(Portal.ADMIN);
                case TEACHER -> portals.add(Portal.TEACHER);
                case STUDENT -> portals.add(Portal.STUDENT);
                default -> {
                    // 未知角色（框架演示角色 test1/test2、已停用角色等）不给任何端
                }
            }
        }
        return portals;
    }

    /**
     * 端的小写键，按 ADMIN &gt; TEACHER &gt; STUDENT 排序，供 {@code /scj/portal/my} 直接返回。
     */
    public static List<String> keys(Set<Portal> portals) {
        if (portals == null || portals.isEmpty()) {
            return List.of();
        }
        List<String> keys = new ArrayList<>();
        for (Portal portal : List.of(Portal.ADMIN, Portal.TEACHER, Portal.STUDENT)) {
            if (portals.contains(portal)) {
                keys.add(portal.name().toLowerCase(Locale.ROOT));
            }
        }
        return keys;
    }

    /**
     * 默认落地端。多角色用户按 ADMIN &gt; TEACHER &gt; STUDENT 取最高一项。
     *
     * @return 无可用端时返回 null，由调用方决定兜底展示
     */
    public static Portal first(Set<Portal> portals) {
        if (portals == null || portals.isEmpty()) {
            return null;
        }
        if (portals.contains(Portal.ADMIN)) {
            return Portal.ADMIN;
        }
        if (portals.contains(Portal.TEACHER)) {
            return Portal.TEACHER;
        }
        return Portal.STUDENT;
    }
}
