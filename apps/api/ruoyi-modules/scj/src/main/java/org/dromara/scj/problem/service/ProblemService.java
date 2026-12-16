package org.dromara.scj.problem.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import cn.hutool.core.bean.BeanUtil;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.course.domain.ScjCourse;
import org.dromara.scj.course.service.CourseService;
import org.dromara.scj.problem.domain.ProblemSaveBo;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.domain.ScjProblemCase;
import org.dromara.scj.problem.domain.ScjProblemSolution;
import org.dromara.scj.problem.mapper.ScjProblemCaseMapper;
import org.dromara.scj.problem.mapper.ScjProblemMapper;
import org.dromara.scj.problem.mapper.ScjProblemSolutionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ProblemService {

    private final ScjProblemMapper problemMapper;
    private final ScjProblemCaseMapper caseMapper;
    private final CourseService courseService;
    private final org.dromara.scj.course.mapper.ScjCourseMapper courseMapper;
    private final org.dromara.scj.activity.mapper.ScjActivityProblemMapper activityProblemMapper;
    private final ScjProblemSolutionMapper solutionMapper;

    public TableDataInfo<ScjProblem> list(ScjProblem query, PageQuery pageQuery) {
        LambdaQueryWrapper<ScjProblem> lqw = Wrappers.lambdaQuery(ScjProblem.class)
            .like(StringUtils.isNotBlank(query.getTitle()), ScjProblem::getTitle, query.getTitle())
            .eq(query.getCourseId() != null, ScjProblem::getCourseId, query.getCourseId())
            .eq(StringUtils.isNotBlank(query.getStatus()), ScjProblem::getStatus, query.getStatus())
            .orderByDesc(ScjProblem::getId);
        if (!LoginHelper.isSuperAdmin()) {
            Long userId = LoginHelper.getUserId();
            if (isTeacher()) {
                // 题库共享：已发布题目对全体教师可见（只读引用），草稿仍只属于出题人。
                lqw.and(w -> w.eq(ScjProblem::getOwnerId, userId)
                    .or(x -> x.eq(ScjProblem::getStatus, "published")));
            } else {
                lqw.eq(ScjProblem::getOwnerId, userId);
            }
        }
        Page<ScjProblem> page = problemMapper.selectPage(pageQuery.build(), lqw);
        if (isTeacher()) {
            maskForeignAnswers(page.getRecords());
        }
        return TableDataInfo.build(page);
    }

    private boolean isTeacher() {
        if (LoginHelper.isSuperAdmin()) {
            return true;
        }
        java.util.Set<String> roles = LoginHelper.getLoginUser() == null
            ? java.util.Set.of() : LoginHelper.getLoginUser().getRolePermission();
        return roles != null && roles.contains(org.dromara.scj.portal.PortalResolver.TEACHER);
    }

    /**
     * 列表里他人题目的标准答案一律抹掉（前端编辑页也走 forViewer）。
     * 逐行查课程会 N+1，这里一次批量取课程再判任课。
     */
    private void maskForeignAnswers(List<ScjProblem> rows) {
        if (LoginHelper.isSuperAdmin() || rows == null || rows.isEmpty()) {
            return;
        }
        Long userId = LoginHelper.getUserId();
        List<Long> courseIds = rows.stream().map(ScjProblem::getCourseId)
            .filter(java.util.Objects::nonNull).distinct().toList();
        java.util.Set<Long> myCourseIds = courseIds.isEmpty() ? java.util.Set.of()
            : courseMapper.selectBatchIds(courseIds).stream()
                .filter(c -> userId.equals(c.getTeacherId()))
                .map(ScjCourse::getId)
                .collect(java.util.stream.Collectors.toSet());
        for (ScjProblem row : rows) {
            boolean mine = userId.equals(row.getOwnerId())
                || (row.getCourseId() != null && myCourseIds.contains(row.getCourseId()));
            if (!mine) {
                row.setAnswerJson(null);
            }
        }
    }

    public ScjProblem getById(Long id) {
        ScjProblem problem = problemMapper.selectById(id);
        if (problem == null) {
            throw new ServiceException("题目不存在");
        }
        if (!LoginHelper.isSuperAdmin()) {
            Long userId = LoginHelper.getUserId();
            boolean staff = userId.equals(problem.getOwnerId()) || isCourseTeacher(problem);
            if (!staff) {
                if (!"published".equals(problem.getStatus())) {
                    throw new ServiceException("无权查看该题目");
                }
                // 已发布题的题面只对教师共享；学生必须是自己活动里的题，
                // 否则可凭可枚举的 id 提前读到考题
                if (!isTeacher() && activityProblemMapper.countStudentVisible(problem.getId(), userId) == 0) {
                    throw new ServiceException("无权查看该题目");
                }
            }
        }
        problem.setBlankCount(blankCountOf(problem.getAnswerJson()));
        return problem;
    }

    /**
     * HTTP 出口脱敏：非出题人/课程教师看不到正确答案。
     * 判分等内部逻辑必须用 {@link #getById}，不能走这里，否则拿不到题目标答。
     */
    public ScjProblem forViewer(ScjProblem problem) {
        if (problem == null || LoginHelper.isSuperAdmin()) {
            return problem;
        }
        Long userId = LoginHelper.getUserId();
        boolean staff = userId.equals(problem.getOwnerId()) || isCourseTeacher(problem);
        if (!staff) {
            problem.setAnswerJson(null);
        }
        return problem;
    }

    private boolean isCourseTeacher(ScjProblem problem) {
        if (problem.getCourseId() == null) {
            return false;
        }
        ScjCourse course = courseMapper.selectById(problem.getCourseId());
        return course != null && LoginHelper.getUserId().equals(course.getTeacherId());
    }

    private Integer blankCountOf(String answerJson) {
        if (StringUtils.isBlank(answerJson) || !cn.hutool.json.JSONUtil.isTypeJSONObject(answerJson)) {
            return null;
        }
        Object blanks = cn.hutool.json.JSONUtil.parseObj(answerJson).get("blanks");
        if (blanks instanceof cn.hutool.json.JSONArray array) {
            return array.size();
        }
        return blanks == null ? null : 1;
    }

    public List<ScjProblemCase> listCases(Long problemId) {
        return caseMapper.selectList(Wrappers.lambdaQuery(ScjProblemCase.class)
            .eq(ScjProblemCase::getProblemId, problemId)
            .orderByAsc(ScjProblemCase::getSortNo));
    }

    public List<ScjProblemCase> listSampleCases(Long problemId) {
        getById(problemId);
        return caseMapper.selectList(Wrappers.lambdaQuery(ScjProblemCase.class)
            .eq(ScjProblemCase::getProblemId, problemId)
            .eq(ScjProblemCase::getSampleFlag, "Y")
            .orderByAsc(ScjProblemCase::getSortNo));
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(ProblemSaveBo bo) {
        if (StringUtils.isBlank(bo.getTitle()) || StringUtils.isBlank(bo.getStatementMd())) {
            throw new ServiceException("题目标题和题面不能为空");
        }
        if (bo.getCourseId() != null) {
            courseService.checkOwner(courseService.getById(bo.getCourseId()));
        }
        ScjProblem problem = BeanUtil.toBean(bo, ScjProblem.class);
        problem.setId(null);
        problem.setOwnerId(LoginHelper.getUserId());
        problem.setStatus(StringUtils.isBlank(problem.getStatus()) ? "draft" : problem.getStatus());
        problem.setDifficulty(problem.getDifficulty() == null ? 2 : problem.getDifficulty());
        problem.setTimeLimitMs(problem.getTimeLimitMs() == null ? 1000 : problem.getTimeLimitMs());
        problem.setMemoryLimitMb(problem.getMemoryLimitMb() == null ? 256 : problem.getMemoryLimitMb());
        problem.setLanguages(StringUtils.isBlank(problem.getLanguages()) ? "python,java,c,cpp" : problem.getLanguages());
        normaliseFunction(problem);
        problemMapper.insert(problem);
        replaceCases(problem.getId(), bo.getCases());
        return problem.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(ProblemSaveBo bo) {
        ScjProblem db = getById(bo.getId());
        checkOwner(db);
        if (StringUtils.isBlank(bo.getTitle())) {
            throw new ServiceException("题目标题不能为空");
        }
        String type = StringUtils.isBlank(bo.getType()) ? "programming" : bo.getType();
        if (!"programming".equals(type) && !"subjective".equals(type) && !ObjectiveGrader.isKnown(type)) {
            throw new ServiceException("未知题型：" + type);
        }
        ScjProblem problem = BeanUtil.toBean(bo, ScjProblem.class);
        problem.setOwnerId(db.getOwnerId());
        normaliseFunction(problem);
        problemMapper.updateById(problem);
        if (StringUtils.isBlank(problem.getFunctionTemplate()) && StringUtils.isNotBlank(db.getFunctionTemplate())) {
            // updateById 的 null 忽略策略清不掉列，退出函数题模式得单独置空。
            problemMapper.update(null, Wrappers.lambdaUpdate(ScjProblem.class)
                .eq(ScjProblem::getId, db.getId())
                .set(ScjProblem::getFunctionTemplate, null)
                .set(ScjProblem::getFunctionLanguage, null));
        }
        replaceCases(db.getId(), bo.getCases());
    }

    /**
     * 函数题：模板必须带 {{code}} 占位，且只允许一种语言。
     * 非编程题不允许挂模板，避免模板被静默忽略。
     */
    private void normaliseFunction(ScjProblem problem) {
        if (StringUtils.isBlank(problem.getFunctionTemplate())) {
            problem.setFunctionTemplate(null);
            problem.setFunctionLanguage(null);
            return;
        }
        String type = StringUtils.isBlank(problem.getType()) ? "programming" : problem.getType();
        if (!"programming".equals(type)) {
            throw new ServiceException("函数题模板仅适用于编程题");
        }
        if (StringUtils.isBlank(problem.getFunctionLanguage())) {
            throw new ServiceException("函数题必须指定语言");
        }
        if (!problem.getFunctionTemplate().contains(FunctionHarness.PLACEHOLDER)) {
            throw new ServiceException("函数题模板缺少 {{code}} 占位");
        }
        problem.setLanguages(problem.getFunctionLanguage());
    }

    @Transactional(rollbackFor = Exception.class)
    public void publish(Long id) {
        ScjProblem problem = getById(id);
        checkOwner(problem);
        String type = StringUtils.isBlank(problem.getType()) ? "programming" : problem.getType();
        if ("programming".equals(type)) {
            Long cases = caseMapper.selectCount(Wrappers.lambdaQuery(ScjProblemCase.class)
                .eq(ScjProblemCase::getProblemId, id));
            if (cases == null || cases == 0) {
                throw new ServiceException("编程题至少需要一个测试用例才能发布");
            }
        } else if (!"subjective".equals(type)) {
            if (StringUtils.isBlank(problem.getAnswerJson())) {
                throw new ServiceException("客观题必须设置正确答案才能发布");
            }
            if (!ObjectiveGrader.isKnown(type)) {
                throw new ServiceException("未知题型：" + type);
            }
        }
        ScjProblem update = new ScjProblem();
        update.setId(id);
        update.setStatus("published");
        problemMapper.updateById(update);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Collection<Long> ids) {
        for (Long id : ids) {
            checkOwner(getById(id));
            Long used = activityProblemMapper.selectCount(Wrappers.lambdaQuery(org.dromara.scj.activity.domain.ScjActivityProblem.class)
                .eq(org.dromara.scj.activity.domain.ScjActivityProblem::getProblemId, id));
            if (used != null && used > 0) {
                throw new ServiceException("题目已被活动引用，请先从活动中移除后再删除");
            }
            problemMapper.deleteById(id);
            caseMapper.delete(Wrappers.lambdaQuery(ScjProblemCase.class).eq(ScjProblemCase::getProblemId, id));
        }
    }

    private void replaceCases(Long problemId, List<ScjProblemCase> cases) {
        if (cases == null) {
            return;
        }
        caseMapper.delete(Wrappers.lambdaQuery(ScjProblemCase.class).eq(ScjProblemCase::getProblemId, problemId));
        int index = 1;
        for (ScjProblemCase item : cases) {
            item.setId(null);
            item.setProblemId(problemId);
            item.setSortNo(item.getSortNo() == null ? index : item.getSortNo());
            item.setScore(item.getScore() == null ? BigDecimal.TEN : item.getScore());
            item.setSampleFlag(StringUtils.isBlank(item.getSampleFlag()) ? "N" : item.getSampleFlag());
            caseMapper.insert(item);
            index++;
        }
    }

    /**
     * 过滤出当前用户有权查看的题目 ID（出题人 / 课程教师 / 超管）。
     */
    public List<Long> ownedIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<ScjProblem> rows = problemMapper.selectList(Wrappers.lambdaQuery(ScjProblem.class)
            .select(ScjProblem::getId, ScjProblem::getOwnerId, ScjProblem::getCourseId)
            .in(ScjProblem::getId, ids));
        if (LoginHelper.isSuperAdmin()) {
            return rows.stream().map(ScjProblem::getId).toList();
        }
        Long userId = LoginHelper.getUserId();
        List<Long> owned = new java.util.ArrayList<>();
        for (ScjProblem problem : rows) {
            if (userId.equals(problem.getOwnerId()) || isCourseTeacher(problem)) {
                owned.add(problem.getId());
            }
        }
        return owned;
    }

    public void checkOwner(ScjProblem problem) {
        if (LoginHelper.isSuperAdmin()) {
            return;
        }
        boolean owner = LoginHelper.getUserId().equals(problem.getOwnerId());
        if (!owner && problem.getCourseId() != null) {
            ScjCourse course = courseService.getById(problem.getCourseId());
            owner = LoginHelper.getUserId().equals(course.getTeacherId());
        }
        if (!owner) {
            throw new ServiceException("无权操作该题目");
        }
    }

    /**
     * 保存参考解。空代码视为删除该语言的参考解。
     *
     * <p>一题一语言一份由这里的"先查后写"保证，没有建数据库唯一键：参考解走逻辑删除，
     * (problem_id, language, del_flag) 唯一键会在反复删除后互相冲突。
     */
    @Transactional(rollbackFor = Exception.class)
    public void saveSolution(Long problemId, String language, String sourceCode) {
        ScjProblem problem = getById(problemId);
        checkOwner(problem);
        if (StringUtils.isBlank(language)) {
            throw new ServiceException("语言不能为空");
        }
        if (!List.of(problem.getLanguages().split(",")).contains(language)) {
            throw new ServiceException("该题目不支持 " + language);
        }
        ScjProblemSolution stored = findSolution(problemId, language);
        if (StringUtils.isBlank(sourceCode)) {
            if (stored != null) {
                solutionMapper.deleteById(stored.getId());
            }
            return;
        }
        if (stored == null) {
            ScjProblemSolution insert = new ScjProblemSolution();
            insert.setProblemId(problemId);
            insert.setLanguage(language);
            insert.setSourceCode(sourceCode);
            solutionMapper.insert(insert);
        } else {
            stored.setSourceCode(sourceCode);
            solutionMapper.updateById(stored);
        }
    }

    public List<ScjProblemSolution> listSolutions(Long problemId) {
        checkOwner(getById(problemId));
        return solutionMapper.selectList(Wrappers.lambdaQuery(ScjProblemSolution.class)
            .eq(ScjProblemSolution::getProblemId, problemId)
            .orderByAsc(ScjProblemSolution::getLanguage));
    }

    /** 自测未自带代码时取该语言参考解；没有返回 null，由调用方决定报错文案。 */
    public String findSolutionCode(Long problemId, String language) {
        ScjProblemSolution stored = findSolution(problemId, language);
        return stored == null ? null : stored.getSourceCode();
    }

    private ScjProblemSolution findSolution(Long problemId, String language) {
        return solutionMapper.selectOne(Wrappers.lambdaQuery(ScjProblemSolution.class)
            .eq(ScjProblemSolution::getProblemId, problemId)
            .eq(ScjProblemSolution::getLanguage, language)
            .orderByAsc(ScjProblemSolution::getId)
            .last("limit 1"));
    }
}
