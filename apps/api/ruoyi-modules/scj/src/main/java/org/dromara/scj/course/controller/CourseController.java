package org.dromara.scj.course.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.scj.course.domain.ScjCourse;
import org.dromara.scj.course.service.CourseService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;

    @ScjPortal({Portal.TEACHER})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/course")
@RequiredArgsConstructor
public class CourseController {

    private final CourseService courseService;

    @GetMapping("/list")
    public TableDataInfo<ScjCourse> list(ScjCourse query, PageQuery pageQuery) {
        return courseService.list(query, pageQuery);
    }

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
    @GetMapping("/my")
    public R<List<ScjCourse>> my() {
        return R.ok(courseService.myCourses());
    }

    @GetMapping("/{id}")
    public R<ScjCourse> get(@PathVariable Long id) {
        courseService.requireCourseVisible(id);
        return R.ok(courseService.getById(id));
    }

    @SaCheckPermission("scj:course:edit")
    @Log(title = "课程", businessType = BusinessType.INSERT)
    @PostMapping
    public R<Long> add(@RequestBody ScjCourse course) {
        return R.ok(courseService.create(course));
    }

    @SaCheckPermission("scj:course:edit")
    @Log(title = "课程", businessType = BusinessType.UPDATE)
    @PutMapping
    public R<Void> edit(@RequestBody ScjCourse course) {
        courseService.update(course);
        return R.ok();
    }

    @SaCheckPermission("scj:course:edit")
    @Log(title = "课程", businessType = BusinessType.DELETE)
    @DeleteMapping("/{ids}")
    public R<Void> remove(@PathVariable @NotNull List<Long> ids) {
        courseService.delete(ids);
        return R.ok();
    }
}
