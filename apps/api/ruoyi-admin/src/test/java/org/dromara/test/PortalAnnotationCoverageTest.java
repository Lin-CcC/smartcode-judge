package org.dromara.test;

import cn.dev33.satoken.annotation.SaIgnore;
import org.dromara.scj.portal.ScjPortal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.io.File;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守的是"新增接口忘了声明端归属"这类静默漏洞：漏标不会报错，只会让那个接口不受端边界保护。
 * 因此这里要求 scj 包下每个对外接口都必须显式声明，除非它本身是免登录的机器入口。
 */
@Tag("dev")
@DisplayName("三端骨架：控制器端归属声明完整")
public class PortalAnnotationCoverageTest {

    private static final String PKG_PATH = "org/dromara/scj";

    private static final List<Class<? extends Annotation>> MAPPINGS = List.of(
        GetMapping.class, PostMapping.class, PutMapping.class,
        DeleteMapping.class, PatchMapping.class, RequestMapping.class);

    @Test
    @DisplayName("每个对外接口都有类级或方法级 @ScjPortal，机器回调除外")
    public void everyEndpointDeclaresPortal() throws Exception {
        URL root = Thread.currentThread().getContextClassLoader().getResource(PKG_PATH);
        assertNotNull(root, "找不到 " + PKG_PATH + " 的编译产物");
        List<String> controllerNames = scanControllers(root);
        // 自检：scj 模块是以 jar 形式被 ruoyi-admin 依赖的，用 File 列举会扫到 0 个类，
        // 断言于是空转通过。没有这条下限，这道门就永远不开火。
        assertTrue(controllerNames.size() >= 10,
            "只扫到 " + controllerNames.size() + " 个控制器，扫描逻辑失效（URL=" + root + "）");

        List<String> missing = new ArrayList<>();
        for (String cls : controllerNames) {
            Class<?> type = Class.forName(cls);
            if (type.isAnnotationPresent(SaIgnore.class)) {
                continue;
            }
            if (type.isAnnotationPresent(ScjPortal.class)) {
                continue;
            }
            for (Method m : type.getDeclaredMethods()) {
                if (!isEndpoint(m)) {
                    continue;
                }
                if (!m.isAnnotationPresent(ScjPortal.class)) {
                    missing.add(type.getName() + "#" + m.getName());
                }
            }
        }
        assertTrue(missing.isEmpty(), "以下对外接口缺 @ScjPortal：\n" + String.join("\n", missing));
    }

    /** 兼容两种打包形态：目录（模块内直接跑）与 jar（被 ruoyi-admin 依赖时）。 */
    private List<String> scanControllers(URL root) throws Exception {
        List<String> out = new ArrayList<>();
        String protocol = root.getProtocol();
        if ("jar".equals(protocol)) {
            String jarPath = root.getPath().substring(0, root.getPath().indexOf("!"));
            try (java.util.jar.JarFile jar = new java.util.jar.JarFile(
                java.net.URLDecoder.decode(jarPath, java.nio.charset.StandardCharsets.UTF_8))) {
                var entries = jar.entries();
                while (entries.hasMoreElements()) {
                    String name = entries.nextElement().getName();
                    if (name.startsWith(PKG_PATH) && name.endsWith("Controller.class") && !name.contains("$")) {
                        out.add(toClassName(name));
                    }
                }
            }
            return out;
        }
        for (File f : collect(toDir(root))) {
            String fileName = f.getName();
            if (fileName.endsWith("Controller.class") && !fileName.contains("$")) {
                out.add(toClassNameFromPath(f.getAbsolutePath()));
            }
        }
        return out;
    }

    /**
     * 本项目路径含中文，URL.getFile() 返回的是百分号编码串，直接 new File() 打不开目录，
     * 扫描会静默得到 0 个类。必须经 URI 还原。
     */
    private File toDir(URL root) throws Exception {
        return new File(root.toURI());
    }

    /** org/dromara/scj/portal/FooController.class -> org.dromara.scj.portal.FooController */
    private String toClassName(String entryName) {
        return entryName.replace('/', '.').replaceAll("\\.class$", "");
    }

    private String toClassNameFromPath(String absolutePath) {
        String normalized = absolutePath.replace('\\', '/');
        return toClassName(normalized.substring(normalized.indexOf(PKG_PATH)));
    }

    /** 只检查真正的对外接口；私有辅助方法（如 requireReadable）不该被要求标注。 */
    private boolean isEndpoint(Method m) {
        return MAPPINGS.stream().anyMatch(m::isAnnotationPresent);
    }

    private List<File> collect(File dir) {
        List<File> out = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null) {
            return out;
        }
        for (File f : files) {
            if (f.isDirectory()) {
                out.addAll(collect(f));
            } else {
                out.add(f);
            }
        }
        return out;
    }
}
