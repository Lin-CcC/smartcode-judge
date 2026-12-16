package org.dromara.scj.problem.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.scj.problem.domain.ProblemSaveBo;
import org.dromara.scj.problem.domain.ProblemSolutionBo;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.domain.ScjProblemCase;
import org.dromara.scj.problem.domain.ScjProblemSolution;
import org.dromara.scj.problem.service.ProblemService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import org.dromara.scj.portal.Portal;
import org.dromara.scj.portal.ScjPortal;

    @ScjPortal({Portal.TEACHER, Portal.STUDENT})
@Validated
@SaCheckLogin
@RestController
@RequestMapping("/scj/problem")
@RequiredArgsConstructor
public class ProblemController {

    private final ProblemService problemService;

    @GetMapping("/list")
    public TableDataInfo<ScjProblem> list(ScjProblem query, PageQuery pageQuery) {
        return problemService.list(query, pageQuery);
    }

    @GetMapping("/{id}")
    public R<ScjProblem> get(@PathVariable Long id) {
        return R.ok(problemService.forViewer(problemService.getById(id)));
    }

    @ScjPortal({Portal.TEACHER})
    @SaCheckPermission("scj:problem:edit")
    @GetMapping("/{id}/cases")
    public R<List<ScjProblemCase>> cases(@PathVariable Long id) {
        problemService.checkOwner(problemService.getById(id));
        return R.ok(problemService.listCases(id));
    }

    @GetMapping("/{id}/samples")
    public R<List<ScjProblemCase>> samples(@PathVariable Long id) {
        return R.ok(problemService.listSampleCases(id));
    }

    @SaCheckPermission("scj:problem:edit")
    @Log(title = "题目", businessType = BusinessType.INSERT)
    @PostMapping
    public R<Long> add(@RequestBody ProblemSaveBo bo) {
        return R.ok(problemService.create(bo));
    }

    @SaCheckPermission("scj:problem:edit")
    @Log(title = "题目", businessType = BusinessType.UPDATE)
    @PutMapping
    public R<Void> edit(@RequestBody ProblemSaveBo bo) {
        problemService.update(bo);
        return R.ok();
    }

    @SaCheckPermission("scj:problem:edit")
    @Log(title = "题目", businessType = BusinessType.UPDATE)
    @PostMapping("/{id}/publish")
    public R<Void> publish(@PathVariable Long id) {
        problemService.publish(id);
        return R.ok();
    }

    @SaCheckPermission("scj:problem:edit")
    @Log(title = "题目", businessType = BusinessType.DELETE)
    @DeleteMapping("/{ids}")
    public R<Void> remove(@PathVariable List<Long> ids) {
        problemService.delete(ids);
        return R.ok();
    }

    /**
     * 参考解是教师的私有资产（里面往往就是答案），必须收在教师端，
     * 不能因为 ProblemController 类级放开了 STUDENT 就顺带对学生可见。
     */
    @ScjPortal({Portal.TEACHER})
    @SaCheckPermission("scj:problem:edit")
    @Log(title = "题目参考解", businessType = BusinessType.UPDATE)
    @PostMapping("/{id}/solution")
    public R<Void> saveSolution(@PathVariable Long id, @RequestBody ProblemSolutionBo bo) {
        problemService.saveSolution(id, bo.getLanguage(), bo.getSourceCode());
        return R.ok();
    }

    @ScjPortal({Portal.TEACHER})
    @SaCheckPermission("scj:problem:edit")
    @GetMapping("/{id}/solution")
    public R<List<ScjProblemSolution>> listSolutions(@PathVariable Long id) {
        return R.ok(problemService.listSolutions(id));
    }
}
