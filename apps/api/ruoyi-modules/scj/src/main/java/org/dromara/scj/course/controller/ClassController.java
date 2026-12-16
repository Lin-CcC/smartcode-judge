package org.dromara.scj.course.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.scj.course.domain.ScjClassMember;
import org.dromara.scj.course.domain.ScjClazz;
import org.dromara.scj.course.service.CourseService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;

    @ScjPortal({Portal.TEACHER})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/class")
@RequiredArgsConstructor
public class ClassController {

    private final CourseService courseService;
    private final org.dromara.scj.common.UserRateGuard rateGuard;

    @GetMapping("/list")
    public R<List<ScjClazz>> list(@RequestParam Long courseId) {
        courseService.requireCourseVisible(courseId);
        List<ScjClazz> list = courseService.listClasses(courseId);
        Long userId = org.dromara.common.satoken.utils.LoginHelper.getUserId();
        boolean admin = org.dromara.common.satoken.utils.LoginHelper.isSuperAdmin();
        if (!admin) {
            for (ScjClazz clazz : list) {
                if (!courseService.isClassTeacher(clazz.getId(), userId)) {
                    clazz.setJoinCode(null);
                }
            }
        }
        return R.ok(list);
    }

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/{id}")
    public R<ScjClazz> get(@PathVariable Long id) {
        courseService.requireClassVisible(id);
        ScjClazz clazz = courseService.getClass(id);
        if (!org.dromara.common.satoken.utils.LoginHelper.isSuperAdmin()
            && !courseService.isClassTeacher(id, org.dromara.common.satoken.utils.LoginHelper.getUserId())) {
            clazz.setJoinCode(null);
        }
        return R.ok(clazz);
    }

    @SaCheckPermission("scj:course:edit")
    @Log(title = "教学班", businessType = BusinessType.INSERT)
    @PostMapping
    public R<Long> add(@RequestBody ScjClazz clazz) {
        return R.ok(courseService.createClass(clazz));
    }

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @Log(title = "加入班级", businessType = BusinessType.INSERT)
    @PostMapping("/join")
    public R<Void> join(@RequestBody Map<String, String> body) {
        rateGuard.require("class-join", 10, 60);
        courseService.joinClass(body.get("joinCode"));
        return R.ok();
    }

    @SaCheckPermission("scj:course:edit")
    @Log(title = "班级成员", businessType = BusinessType.INSERT)
    @PostMapping("/{id}/members")
    public R<Void> addMembers(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        courseService.requireClassTeacher(id);
        Object raw = body.get("userIds");
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new org.dromara.common.core.exception.ServiceException("请至少选择一个用户");
        }
        List<Long> userIds = new java.util.ArrayList<>();
        for (Object element : list) {
            String text = String.valueOf(element).trim();
            try {
                userIds.add(Long.valueOf(text));
            } catch (NumberFormatException e) {
                throw new org.dromara.common.core.exception.ServiceException("用户 ID 格式不正确：" + text);
            }
        }
        courseService.addMembers(id, userIds, (String) body.get("role"));
        return R.ok();
    }

    @GetMapping("/{id}/members")
    public R<List<ScjClassMember>> members(@PathVariable Long id) {
        courseService.requireClassTeacher(id);
        return R.ok(courseService.listMembers(id));
    }
}
