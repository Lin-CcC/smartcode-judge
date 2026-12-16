package org.dromara.scj.activity.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.core.utils.ServletUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ActivitySaveBo;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.domain.ScjActivityClass;
import org.dromara.scj.activity.domain.ScjActivityProblem;
import org.dromara.scj.activity.domain.ScjAttempt;
import org.dromara.scj.activity.mapper.ScjActivityClassMapper;
import org.dromara.scj.activity.mapper.ScjActivityMapper;
import org.dromara.scj.activity.mapper.ScjActivityProblemMapper;
import org.dromara.scj.activity.mapper.ScjAttemptMapper;
import org.dromara.scj.course.domain.ScjClazz;
import org.dromara.scj.course.service.CourseService;
import org.dromara.scj.exam.domain.ScjExamIncident;
import org.dromara.scj.exam.domain.ScjExamSeat;
import org.dromara.scj.exam.domain.ScjExamSession;
import org.dromara.scj.exam.mapper.ScjExamIncidentMapper;
import org.dromara.scj.exam.mapper.ScjExamSeatMapper;
import org.dromara.scj.exam.mapper.ScjExamSessionMapper;
import org.dromara.scj.grade.service.GradeService;
import org.dromara.scj.problem.domain.ScjProblem;
import org.dromara.scj.problem.service.ProblemService;
import org.dromara.scj.proctor.service.ExamClientGate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ActivityService {

    private final ScjActivityMapper activityMapper;
    private final ScjActivityClassMapper activityClassMapper;
    private final ScjActivityProblemMapper activityProblemMapper;
    private final ScjAttemptMapper attemptMapper;
    private final CourseService courseService;
    private final ProblemService problemService;
    private final GradeService gradeService;
    private final ScjExamSessionMapper examSessionMapper;
    private final ScjExamSeatMapper examSeatMapper;
    private final ScjExamIncidentMapper incidentMapper;
    private final ExamClientGate examClientGate;
    private final org.dromara.scj.course.service.LanguagePolicyService languagePolicy;

    public TableDataInfo<ScjActivity> list(ScjActivity query, PageQuery pageQuery) {
        LambdaQueryWrapper<ScjActivity> lqw = Wrappers.lambdaQuery(ScjActivity.class)
            .eq(query.getCourseId() != null, ScjActivity::getCourseId, query.getCourseId())
            .eq(StringUtils.isNotBlank(query.getKind()), ScjActivity::getKind, query.getKind())
            .eq(StringUtils.isNotBlank(query.getStatus()), ScjActivity::getStatus, query.getStatus())
            .orderByDesc(ScjActivity::getId);
        if (query.getClassId() != null) {
            lqw.inSql(ScjActivity::getId, classIdsSubQuery(List.of(query.getClassId())));
        }
        if (!LoginHelper.isSuperAdmin()) {
            Set<Long> classIds = visibleClassIds();
            if (classIds.isEmpty()) {
                return TableDataInfo.build(new Page<ScjActivity>());
            }
            lqw.inSql(ScjActivity::getId, classIdsSubQuery(classIds));
        }
        Page<ScjActivity> page = activityMapper.selectPage(pageQuery.build(), lqw);
        fillClassIds(page.getRecords());
        return TableDataInfo.build(page);
    }

    /**
     * 当前用户可见的班级：自己所在的班 + 自己任教课程下的班。
     */
    private Set<Long> visibleClassIds() {
        Long userId = LoginHelper.getUserId();
        Set<Long> classIds = new LinkedHashSet<>(courseService.myClassIds(userId));
        classIds.addAll(courseService.myTaughtClassIds(userId));
        return classIds;
    }

    public List<ScjActivity> myActivities() {
        Long userId = LoginHelper.getUserId();
        if (LoginHelper.isSuperAdmin()) {
            List<ScjActivity> all = activityMapper.selectList(Wrappers.lambdaQuery(ScjActivity.class)
                .ne(ScjActivity::getStatus, "draft")
                .orderByDesc(ScjActivity::getStartAt));
            fillClassIds(all);
            return all;
        }
        Set<Long> classIds = visibleClassIds();
        if (classIds.isEmpty()) {
            return List.of();
        }
        List<ScjActivity> rows = activityMapper.selectList(Wrappers.lambdaQuery(ScjActivity.class)
            .inSql(ScjActivity::getId, classIdsSubQuery(classIds))
            .ne(ScjActivity::getStatus, "draft")
            .orderByDesc(ScjActivity::getStartAt));
        fillClassIds(rows);
        return rows;
    }

    /** 活动关联的全部教学班；历史数据或写入失败时退回主班，保证调用方永不拿到空集。 */
    public List<Long> classIdsOf(Long activityId) {
        List<Long> classIds = activityClassMapper.selectList(Wrappers.lambdaQuery(ScjActivityClass.class)
                .eq(ScjActivityClass::getActivityId, activityId))
            .stream().map(ScjActivityClass::getClassId).distinct().toList();
        if (classIds.isEmpty()) {
            ScjActivity activity = activityMapper.selectById(activityId);
            return activity == null || activity.getClassId() == null ? List.of() : List.of(activity.getClassId());
        }
        return classIds;
    }

    public void fillClassIds(List<ScjActivity> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        List<Long> ids = rows.stream().map(ScjActivity::getId).toList();
        Map<Long, List<Long>> grouped = new HashMap<>();
        for (ScjActivityClass link : activityClassMapper.selectList(Wrappers.lambdaQuery(ScjActivityClass.class)
            .in(ScjActivityClass::getActivityId, ids))) {
            grouped.computeIfAbsent(link.getActivityId(), k -> new ArrayList<>()).add(link.getClassId());
        }
        for (ScjActivity row : rows) {
            List<Long> classIds = grouped.get(row.getId());
            row.setClassIds(classIds == null || classIds.isEmpty()
                ? (row.getClassId() == null ? List.of() : List.of(row.getClassId()))
                : classIds);
        }
        Set<Long> all = rows.stream().flatMap(row -> row.getClassIds().stream()).collect(Collectors.toSet());
        Map<Long, String> names = courseService.classNames(all);
        if (names == null) {
            names = Map.of();
        }
        for (ScjActivity row : rows) {
            row.setClassNames(row.getClassIds().stream().map(names::get).filter(Objects::nonNull).toList());
        }
    }

    public boolean isActivityMember(ScjActivity activity, Long userId) {
        for (Long classId : classIdsOf(activity.getId())) {
            if (courseService.isMember(classId, userId)) {
                return true;
            }
        }
        return false;
    }

    public boolean isActivityTeacher(ScjActivity activity, Long userId) {
        for (Long classId : classIdsOf(activity.getId())) {
            if (courseService.isClassTeacher(classId, userId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 解析本活动的班级集合：显式 classIds 优先，其次单个 classId，最后沿用库里已有关系。
     * 每个班都必须存在且属于当前教师可管理的课程，避免借改班把活动挂到别人的课上。
     */
    private List<Long> resolveClassIds(ActivitySaveBo bo, ScjActivity db) {
        List<Long> classIds = bo.getClassIds() == null ? List.of() : bo.getClassIds();
        if (classIds.isEmpty() && bo.getClassId() != null) {
            classIds = List.of(bo.getClassId());
        }
        if (classIds.isEmpty() && db != null) {
            classIds = classIdsOf(db.getId());
        }
        if (classIds.isEmpty()) {
            throw new ServiceException("请选择教学班");
        }
        Set<Long> distinct = new LinkedHashSet<>(classIds);
        distinct.remove(null);
        if (distinct.isEmpty()) {
            throw new ServiceException("请选择教学班");
        }
        Long courseId = null;
        for (Long classId : distinct) {
            ScjClazz clazz = courseService.getClass(classId);
            courseService.checkOwner(courseService.getById(clazz.getCourseId()));
            if (courseId == null) {
                courseId = clazz.getCourseId();
            } else if (!courseId.equals(clazz.getCourseId())) {
                throw new ServiceException("多班发布的教学班必须属于同一门课程");
            }
        }
        return new ArrayList<>(distinct);    }

    private void replaceClasses(Long activityId, List<Long> classIds) {
        activityClassMapper.delete(Wrappers.lambdaQuery(ScjActivityClass.class)
            .eq(ScjActivityClass::getActivityId, activityId));
        for (Long classId : classIds) {
            ScjActivityClass link = new ScjActivityClass();
            link.setActivityId(activityId);
            link.setClassId(classId);
            link.setCreateTime(new Date());
            activityClassMapper.insert(link);
        }
    }

    private String classIdsSubQuery(java.util.Collection<Long> ids) {
        return "SELECT activity_id FROM scj_activity_class WHERE class_id IN ("
            + ids.stream().map(String::valueOf).collect(Collectors.joining(",")) + ")";
    }

    /**
     * 学生端题目集列表：带服务端算出的分区与题数，进行中优先、未开始次之、已结束沉底。
     *
     * <p>题数走一次分组查询，不逐条 count——列表页 N+1 在教室共享出口 IP 下会被放大成明显卡顿。
     */
    public List<org.dromara.scj.activity.domain.vo.MyActivityVo> myActivitiesWithPhase() {
        List<ScjActivity> rows = myActivities();
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = rows.stream().map(ScjActivity::getId).toList();
        java.util.Map<Long, Integer> counts = new java.util.HashMap<>();
        for (java.util.Map<String, Object> row : activityProblemMapper.selectMaps(
            Wrappers.<ScjActivityProblem>query()
                .select("activity_id AS activityId", "COUNT(*) AS cnt")
                .in("activity_id", ids)
                .groupBy("activity_id"))) {
            Object key = row.get("activityId");
            Object value = row.get("cnt");
            if (key != null && value != null) {
                counts.put(Long.valueOf(String.valueOf(key)), Integer.valueOf(String.valueOf(value)));
            }
        }
        return org.dromara.scj.activity.domain.vo.MyActivityVo.ordered(rows, counts, new Date());
    }

    public ScjActivity getById(Long id) {
        ScjActivity activity = activityMapper.selectById(id);
        if (activity == null) {
            throw new ServiceException("活动不存在");
        }
        return activity;
    }

    public List<ScjActivityProblem> problems(Long activityId) {
        return activityProblemMapper.selectList(Wrappers.lambdaQuery(ScjActivityProblem.class)
            .eq(ScjActivityProblem::getActivityId, activityId)
            .orderByAsc(ScjActivityProblem::getSortNo));
    }

    /** 某题在本活动下的有效语言集；判据全在 LanguagePolicy，这里只负责取数。 */
    public List<String> allowedLanguages(ScjActivity activity, Long problemId) {
        return languagePolicy.allowedFor(activity, problemService.getById(problemId));
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(ActivitySaveBo bo) {
        List<Long> classIds = resolveClassIds(bo, null);
        ScjClazz primary = courseService.getClass(classIds.get(0));
        if (StringUtils.isBlank(bo.getTitle())) {
            throw new ServiceException("活动标题不能为空");
        }
        if (bo.getStartAt() == null || bo.getEndAt() == null || !bo.getStartAt().before(bo.getEndAt())) {
            throw new ServiceException("开始时间必须早于结束时间");
        }
        if (bo.getDurationMin() != null && bo.getDurationMin() <= 0) {
            throw new ServiceException("考试时长必须大于 0（不限时请留空）");
        }
        ScjActivity activity = new ScjActivity();
        activity.setCourseId(primary.getCourseId());
        activity.setClassId(primary.getId());
        activity.setTitle(bo.getTitle());
        activity.setKind(StringUtils.isBlank(bo.getKind()) ? "homework" : bo.getKind());
        activity.setStartAt(bo.getStartAt());
        activity.setEndAt(bo.getEndAt());
        activity.setDurationMin(bo.getDurationMin());
        activity.setSettingsJson(bo.getSettingsJson());
        activity.setStatus("draft");
        activityMapper.insert(activity);
        replaceClasses(activity.getId(), classIds);
        replaceProblems(activity.getId(), bo.getProblems());
        return activity.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(ActivitySaveBo bo) {
        ScjActivity db = getById(bo.getId());
        requireTeacher(db);
        if (!"draft".equals(db.getStatus())) {
            throw new ServiceException("已发布的活动不能修改，请先关闭");
        }
        ScjClazz clazz = courseService.getClass(bo.getClassId() == null ? db.getClassId() : bo.getClassId());
        courseService.checkOwner(courseService.getById(clazz.getCourseId()));
        if (bo.getTitle() != null && bo.getTitle().isBlank()) {
            throw new ServiceException("活动标题不能为空");
        }
        Date startAt = bo.getStartAt() == null ? db.getStartAt() : bo.getStartAt();
        Date endAt = bo.getEndAt() == null ? db.getEndAt() : bo.getEndAt();
        if (startAt == null || endAt == null || !startAt.before(endAt)) {
            throw new ServiceException("开始时间必须早于结束时间");
        }
        if (bo.getDurationMin() != null && bo.getDurationMin() <= 0) {
            throw new ServiceException("考试时长必须大于 0（不限时请留空）");
        }
        List<Long> classIds = resolveClassIds(bo, db);
        ScjClazz primary = courseService.getClass(classIds.get(0));
        ScjActivity update = new ScjActivity();
        update.setId(db.getId());
        update.setClassId(primary.getId());
        update.setCourseId(primary.getCourseId());
        update.setTitle(bo.getTitle());
        update.setKind(bo.getKind());
        update.setStartAt(startAt);
        update.setEndAt(endAt);
        update.setDurationMin(bo.getDurationMin());
        update.setSettingsJson(bo.getSettingsJson());
        activityMapper.updateById(update);
        replaceClasses(db.getId(), classIds);
        replaceProblems(db.getId(), bo.getProblems());
    }

    @Transactional(rollbackFor = Exception.class)
    public void publish(Long id) {
        ScjActivity activity = getById(id);
        requireTeacher(activity);
        List<ScjActivityProblem> items = problems(id);
        if (items.isEmpty()) {
            throw new ServiceException("请先添加题目");
        }
        List<String> unfit = new java.util.ArrayList<>();
        String frozen = null;
        for (ScjActivityProblem item : items) {
            ScjProblem problem = problemService.getById(item.getProblemId());
            if (!"published".equals(problem.getStatus())) {
                throw new ServiceException("题目《" + problem.getTitle() + "》尚未发布");
            }
            String type = problem.getType() == null ? "programming" : problem.getType();
            if (!"programming".equals(type)) {
                continue;
            }
            List<String> allowed = languagePolicy.allowedFor(activity, problem);
            if (allowed.isEmpty()) {
                unfit.add(problem.getTitle());
            } else if (frozen == null) {
                frozen = String.join(",", allowed);
            }
        }
        if (!unfit.isEmpty()) {
            throw new ServiceException("以下题目与本题目集要求的语言无交集：" + String.join("、", unfit));
        }
        ScjActivity update = new ScjActivity();
        update.setId(id);
        update.setStatus("published");
        update.setLanguages(frozen);
        activityMapper.updateById(update);
    }

    @Transactional(rollbackFor = Exception.class)
    public void close(Long id) {
        ScjActivity activity = getById(id);
        requireTeacher(activity);
        ScjActivity update = new ScjActivity();
        update.setId(id);
        update.setStatus("closed");
        activityMapper.updateById(update);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        ScjActivity activity = getById(id);
        requireTeacher(activity);
        if (!"draft".equals(activity.getStatus())) {
            throw new ServiceException("只能删除草稿活动");
        }
        activityMapper.deleteById(id);
        activityClassMapper.delete(Wrappers.lambdaQuery(ScjActivityClass.class)
            .eq(ScjActivityClass::getActivityId, id));
        activityProblemMapper.delete(Wrappers.lambdaQuery(ScjActivityProblem.class)
            .eq(ScjActivityProblem::getActivityId, id));
    }

    @Transactional(rollbackFor = Exception.class)
    public ScjAttempt start(Long activityId) {
        ScjActivity activity = getById(activityId);
        if (!"published".equals(activity.getStatus())) {
            throw new ServiceException("活动未发布");
        }
        Date now = new Date();
        if (now.before(activity.getStartAt())) {
            throw new ServiceException("活动尚未开始");
        }
        if (now.after(activity.getEndAt())) {
            throw new ServiceException("活动已结束");
        }
        Long userId = LoginHelper.getUserId();
        if (!isActivityMember(activity, userId)) {
            throw new ServiceException("你不在该教学班中");
        }
        // 只要该活动已有场次，就必须按场次的时间与状态作答：
        // 归档后再开考会造出监考台看不见的“幽灵考生”，草稿场次则说明考试还没安排完。
        // 一个活动可能有多个场次（多考场/补考），学生必须按自己被分座的场次作答，不能取“最新场次”。
        List<ScjExamSession> sessions = examSessionMapper.selectList(Wrappers.lambdaQuery(ScjExamSession.class)
            .eq(ScjExamSession::getActivityId, activityId)
            .orderByDesc(ScjExamSession::getId));
        ScjExamSession session = sessions.isEmpty() ? null : sessions.get(0);
        ScjExamSeat seat = null;
        for (ScjExamSession candidate : sessions) {
            ScjExamSeat found = examSeatMapper.selectOne(Wrappers.lambdaQuery(ScjExamSeat.class)
                .eq(ScjExamSeat::getSessionId, candidate.getId())
                .eq(ScjExamSeat::getUserId, userId).last("limit 1"));
            if (found != null) {
                session = candidate;
                seat = found;
                break;
            }
        }
        ScjAttempt exists = attemptMapper.selectOne(Wrappers.lambdaQuery(ScjAttempt.class)
            .eq(ScjAttempt::getActivityId, activityId)
            .eq(ScjAttempt::getUserId, userId));
        if (exists != null) {
            // 已有作答也必须过客户端门禁：否则先在 Web 端开考、再开启 client_required，就能永久绕过授权。
            if (session != null && seat != null) {
                examClientGate.requireAuthorized(session, userId);
            }
            return exists;
        }
        if (session != null) {
            if ("closed".equals(session.getStatus())) {
                throw new ServiceException("本场考试已归档，无法作答");
            }
            if ("draft".equals(session.getStatus())) {
                throw new ServiceException("考试场次尚未发布，请等待监考教师发布");
            }
            if (now.before(session.getStartAt())) {
                throw new ServiceException("本场考试尚未开始");
            }
            if (now.after(session.getEndAt())) {
                throw new ServiceException("本场考试已结束");
            }
            // 正式考试（已发布场次）必须先分座并签到，否则监考台名册对不上实际入座的人。
            if (seat == null) {
                throw new ServiceException("本场考试尚未为你分配座位，请联系监考教师");
            }
            if (seat.getCheckedInAt() == null) {
                throw new ServiceException("请先在考场签到后再开始作答（座位 " + seat.getSeatNo() + "）");
            }
            examClientGate.requireAuthorized(session, userId);
        }
        ScjAttempt attempt = new ScjAttempt();
        attempt.setActivityId(activityId);
        attempt.setUserId(userId);
        attempt.setStartedAt(now);
        attempt.setDeadlineAt(serverDeadline(activity, now));
        attempt.setStatus("in_progress");
        try {
            attempt.setIpFirst(ServletUtils.getClientIP());
            String ua = ServletUtils.getRequest().getHeader("User-Agent");
            attempt.setUaFirst(ua == null ? null : ua.substring(0, Math.min(500, ua.length())));
        } catch (Exception ignored) {
            // 非 Web 上下文（如内部调用）取不到请求，不影响开考
        }
        if (session != null) {
            attempt.setSessionId(session.getId());
        }
        attemptMapper.insert(attempt);
        return attempt;
    }

    /**
     * 服务端截止时间：min(活动结束时间, 开始作答 + 时长)。学生刷新、断线、改本机时间都不会延长它。
     */
    public static Date serverDeadline(ScjActivity activity, Date startedAt) {
        Date deadline = activity.getEndAt();
        if (activity.getDurationMin() != null && activity.getDurationMin() > 0) {
            Date byDuration = new Date(startedAt.getTime() + activity.getDurationMin() * 60_000L);
            if (deadline == null || byDuration.before(deadline)) {
                deadline = byDuration;
            }
        }
        return deadline;
    }

    /**
     * 超时未交卷的作答：自动交卷（以已保存的作答与最后一次提交为准）。
     */
    @Transactional(rollbackFor = Exception.class)
    public int autoSubmitOverdue() {
        List<ScjAttempt> overdue = attemptMapper.selectList(Wrappers.lambdaQuery(ScjAttempt.class)
            .eq(ScjAttempt::getStatus, "in_progress")
            .isNotNull(ScjAttempt::getDeadlineAt)
            .lt(ScjAttempt::getDeadlineAt, new Date()));
        for (ScjAttempt attempt : overdue) {
            attempt.setSubmittedAt(new Date());
            attempt.setStatus("submitted");
            attemptMapper.updateById(attempt);
            gradeService.recompute(attempt.getActivityId(), attempt.getUserId());
            attempt.setStatus("graded");
            attemptMapper.updateById(attempt);
            ScjExamIncident incident = new ScjExamIncident();
            incident.setSessionId(attempt.getSessionId());
            incident.setActivityId(attempt.getActivityId());
            incident.setUserId(attempt.getUserId());
            incident.setType("force_submit");
            incident.setLevel("warn");
            incident.setDetail("到达服务端截止时间，系统自动交卷");
            incident.setStatus("open");
            incidentMapper.insert(incident);
        }
        return overdue.size();
    }

    /**
     * 考生自报行为（心跳、切屏、粘贴）的归属校验：必须已经在作答该活动。
     *
     * <p>这里刻意不用 requireVisible —— 它是"能不能看见"的读权限，教师与管理员恒为真，
     * 于是他们能给自己刷在线状态、往考试事件表里注入记录（实测超管心跳成功）。
     * 自报类接口只应属于真正的考生。
     */
    public void requireSelfAttempt(ScjActivity activity, Long userId) {
        ScjAttempt attempt = attemptMapper.selectOne(Wrappers.lambdaQuery(ScjAttempt.class)
            .eq(ScjAttempt::getActivityId, activity.getId())
            .eq(ScjAttempt::getUserId, userId));
        if (attempt == null) {
            throw new ServiceException("你未参加该活动，不能上报考试端行为");
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public ScjAttempt submit(Long attemptId) {
        ScjAttempt attempt = getAttempt(attemptId);
        if (!attempt.getUserId().equals(LoginHelper.getUserId()) && !LoginHelper.isSuperAdmin()) {
            throw new ServiceException("无权交卷");
        }
        if (!"in_progress".equals(attempt.getStatus())) {
            return attempt;
        }
        attempt.setSubmittedAt(new Date());
        attempt.setStatus("submitted");
        attemptMapper.updateById(attempt);
        gradeService.recompute(attempt.getActivityId(), attempt.getUserId());
        attempt.setStatus("graded");
        attemptMapper.updateById(attempt);
        return attempt;
    }

    public ScjAttempt getAttempt(Long attemptId) {
        ScjAttempt attempt = attemptMapper.selectById(attemptId);
        if (attempt == null) {
            throw new ServiceException("作答记录不存在");
        }
        return attempt;
    }

    public ScjAttempt myAttempt(Long activityId) {
        return attemptMapper.selectOne(Wrappers.lambdaQuery(ScjAttempt.class)
            .eq(ScjAttempt::getActivityId, activityId)
            .eq(ScjAttempt::getUserId, LoginHelper.getUserId()));
    }

    private void replaceProblems(Long activityId, List<ActivitySaveBo.Item> items) {
        if (items == null) {
            return;
        }
        Set<Long> seen = new LinkedHashSet<>();
        for (ActivitySaveBo.Item item : items) {
            if (item.getProblemId() == null) {
                throw new ServiceException("题目不能为空");
            }
            if (!seen.add(item.getProblemId())) {
                throw new ServiceException("同一题目不能重复添加");
            }
            if (item.getScore() != null && item.getScore().signum() <= 0) {
                throw new ServiceException("题目分值必须大于 0");
            }
        }
        activityProblemMapper.delete(Wrappers.lambdaQuery(ScjActivityProblem.class)
            .eq(ScjActivityProblem::getActivityId, activityId));
        int index = 1;
        for (ActivitySaveBo.Item item : items) {
            ScjActivityProblem row = new ScjActivityProblem();
            row.setActivityId(activityId);
            row.setProblemId(item.getProblemId());
            row.setScore(item.getScore() == null ? new BigDecimal("100") : item.getScore());
            row.setSortNo(item.getSortNo() == null ? index : item.getSortNo());
            activityProblemMapper.insert(row);
            index++;
        }
    }

    public void requireTeacher(ScjActivity activity) {
        if (LoginHelper.isSuperAdmin()) {
            return;
        }
        if (!isActivityTeacher(activity, LoginHelper.getUserId())) {
            throw new ServiceException("无权管理该活动");
        }
    }

    public boolean isTeacher(ScjActivity activity) {
        return isActivityTeacher(activity, LoginHelper.getUserId());
    }

    public void requireVisible(ScjActivity activity) {
        if (LoginHelper.isSuperAdmin() || isActivityTeacher(activity, LoginHelper.getUserId())) {
            return;
        }
        if ("draft".equals(activity.getStatus())) {
            throw new ServiceException("活动未发布");
        }
        if (!isActivityMember(activity, LoginHelper.getUserId())) {
            throw new ServiceException("你不在该教学班中");
        }
    }
}
