package org.dromara.scj.portal;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明该控制器（或其中某个接口）属于哪些端。方法级优先于类级。
 *
 * <p>漏标不会报错，只会让那个接口不受端边界保护，因此由 PortalAnnotationCoverageTest
 * 在构建期强制补全，不给"忘了标"留成静默的越权口子。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface ScjPortal {
    Portal[] value();
}
