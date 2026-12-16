package org.dromara.scj.portal.vo;

import lombok.Data;

import java.util.List;

/**
 * 当前登录用户可进入的端。前端只消费这里的结果决定落地页与侧栏分组，
 * 不在 TypeScript 里再抄一份角色→端映射。
 */
@Data
public class PortalInfoVo {

    /** 可进入的端，小写 student|teacher|admin，按 ADMIN &gt; TEACHER &gt; STUDENT 排序 */
    private List<String> portals;

    /** 默认落地端；无任何端时为 null，前端兜底展示 */
    private String defaultPortal;

    /** 昵称，供首页问候 */
    private String nickname;
}
