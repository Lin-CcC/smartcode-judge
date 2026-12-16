package org.dromara.scj.course.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.course.domain.ScjClassMember;
import org.dromara.scj.course.domain.ScjClazz;
import org.dromara.scj.course.domain.ScjCourse;
import org.dromara.scj.course.mapper.ScjClassMemberMapper;
import org.dromara.scj.course.mapper.ScjClazzMapper;
import org.dromara.scj.course.mapper.ScjCourseMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CourseService {

    private final ScjCourseMapper courseMapper;
    private final ScjClazzMapper classMapper;
    private final ScjClassMemberMapper memberMapper;

    public TableDataInfo<ScjCourse> list(ScjCourse query, PageQuery pageQuery) {
        LambdaQueryWrapper<ScjCourse> lqw = Wrappers.lambdaQuery(ScjCourse.class)
            .like(StringUtils.isNotBlank(query.getName()), ScjCourse::getName, query.getName())
            .like(StringUtils.isNotBlank(query.getCode()), ScjCourse::getCode, query.getCode())
            .eq(StringUtils.isNotBlank(query.getStatus()), ScjCourse::getStatus, query.getStatus())
            .orderByDesc(ScjCourse::getId);
        if (!LoginHelper.isSuperAdmin()) {
            Long userId = LoginHelper.getUserId();
            List<Long> joined = myClassIds(userId);
            List<Long> courseIds = joined.isEmpty() ? List.of(-1L) : classMapper.selectBatchIds(joined).stream()
                .map(ScjClazz::getCourseId).distinct().toList();
            lqw.and(w -> w.eq(ScjCourse::getTeacherId, userId)
                .or(x -> x.in(ScjCourse::getId, courseIds)));
        }
        Page<ScjCourse> page = courseMapper.selectPage(pageQuery.build(), lqw);
        return TableDataInfo.build(page);
    }

    public List<ScjCourse> myCourses() {
        Long userId = LoginHelper.getUserId();
        if (LoginHelper.isSuperAdmin()) {
            return courseMapper.selectList(Wrappers.lambdaQuery(ScjCourse.class).orderByDesc(ScjCourse::getId));
        }
        List<Long> joined = memberMapper.selectList(Wrappers.lambdaQuery(ScjClassMember.class)
                .eq(ScjClassMember::getUserId, userId)
                .eq(ScjClassMember::getStatus, "active"))
            .stream()
            .map(ScjClassMember::getClassId)
            .toList();
        List<Long> courseIds = joined.isEmpty() ? List.of(-1L) : classMapper.selectBatchIds(joined).stream()
            .map(ScjClazz::getCourseId)
            .distinct()
            .toList();
        return courseMapper.selectList(Wrappers.lambdaQuery(ScjCourse.class)
            .and(w -> w.eq(ScjCourse::getTeacherId, userId)
                .or(!courseIds.isEmpty(), x -> x.in(ScjCourse::getId, courseIds)))
            .orderByDesc(ScjCourse::getId));
    }

    public ScjCourse getById(Long id) {
        ScjCourse course = courseMapper.selectById(id);
        if (course == null) {
            throw new ServiceException("课程不存在");
        }
        return course;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(ScjCourse course) {
        if (StringUtils.isBlank(course.getCode()) || StringUtils.isBlank(course.getName())) {
            throw new ServiceException("课程编号和名称不能为空");
        }
        Long exists = courseMapper.selectCount(Wrappers.lambdaQuery(ScjCourse.class)
            .eq(ScjCourse::getCode, course.getCode()));
        if (exists != null && exists > 0) {
            throw new ServiceException("课程编号已存在");
        }
        course.setId(null);
        course.setTeacherId(LoginHelper.isSuperAdmin() && course.getTeacherId() != null
            ? course.getTeacherId() : LoginHelper.getUserId());
        course.setStatus(StringUtils.isBlank(course.getStatus()) ? "active" : course.getStatus());
        course.setLanguages(LanguagePolicy.normalizeRequired(course.getLanguages()));
        courseMapper.insert(course);
        return course.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void update(ScjCourse course) {
        ScjCourse db = getById(course.getId());
        checkOwner(db);
        course.setTeacherId(db.getTeacherId());
        if (course.getLanguages() != null) {
            String normalized = LanguagePolicy.normalizeRequired(course.getLanguages());
            // updateById 默认忽略 null 字段（全局没配 update-strategy，实体也没显式策略），
            // 所以"显式取消语言限制"必须落成空串；写成 null 会被静默丢弃，界面改了库里没变。
            course.setLanguages(normalized == null ? "" : normalized);
        }
        courseMapper.updateById(course);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Collection<Long> ids) {
        for (Long id : ids) {
            checkOwner(getById(id));
            Long classes = classMapper.selectCount(Wrappers.lambdaQuery(ScjClazz.class).eq(ScjClazz::getCourseId, id));
            if (classes != null && classes > 0) {
                throw new ServiceException("课程下仍有班级，不能删除");
            }
            courseMapper.deleteById(id);
        }
    }

    public List<ScjClazz> listClasses(Long courseId) {
        getById(courseId);
        return classMapper.selectList(Wrappers.lambdaQuery(ScjClazz.class)
            .eq(ScjClazz::getCourseId, courseId)
            .orderByDesc(ScjClazz::getId));
    }

    /** 班级 id → 名称，供列表页一次性回填，避免逐行查询。 */
    public java.util.Map<Long, String> classNames(java.util.Collection<Long> classIds) {
        java.util.Map<Long, String> names = new java.util.HashMap<>();
        if (classIds == null || classIds.isEmpty()) {
            return names;
        }
        for (ScjClazz clazz : classMapper.selectBatchIds(classIds)) {
            names.put(clazz.getId(), clazz.getName());
        }
        return names;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createClass(ScjClazz clazz) {
        ScjCourse course = getById(clazz.getCourseId());
        checkOwner(course);
        if (StringUtils.isBlank(clazz.getName())) {
            throw new ServiceException("班级名称不能为空");
        }
        if (StringUtils.isBlank(clazz.getJoinCode())) {
            clazz.setJoinCode("C" + System.currentTimeMillis());
        }
        clazz.setId(null);
        clazz.setStatus(StringUtils.isBlank(clazz.getStatus()) ? "active" : clazz.getStatus());
        classMapper.insert(clazz);
        return clazz.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void joinClass(String joinCode) {
        ScjClazz clazz = classMapper.selectOne(Wrappers.lambdaQuery(ScjClazz.class)
            .eq(ScjClazz::getJoinCode, joinCode)
            .eq(ScjClazz::getStatus, "active"));
        if (clazz == null) {
            throw new ServiceException("加入码无效");
        }
        Long userId = LoginHelper.getUserId();
        // 加入码会把持有人写成 memberRole="student"。教师或管理员凭码加入后，会污染该班的
        // 应考人数、排名与考试名册（实测：教师能混进他班），因此只允许学生账号入班。
        java.util.Set<String> roles = LoginHelper.getLoginUser() == null
            ? java.util.Set.of() : LoginHelper.getLoginUser().getRolePermission();
        if (roles != null && (roles.contains("scj_teacher") || roles.contains("scj_org_admin")
            || roles.contains("superadmin"))) {
            throw new ServiceException("教师或管理员账号不能以学生身份加入班级");
        }
        Long exists = memberMapper.selectCount(Wrappers.lambdaQuery(ScjClassMember.class)
            .eq(ScjClassMember::getClassId, clazz.getId())
            .eq(ScjClassMember::getUserId, userId));
        if (exists != null && exists > 0) {
            return;
        }
        ScjClassMember member = new ScjClassMember();
        member.setClassId(clazz.getId());
        member.setUserId(userId);
        member.setMemberRole("student");
        member.setStatus("active");
        memberMapper.insert(member);
    }

    @Transactional(rollbackFor = Exception.class)
    public void addMembers(Long classId, List<Long> userIds, String role) {
        ScjClazz clazz = classMapper.selectById(classId);
        if (clazz == null) {
            throw new ServiceException("班级不存在");
        }
        checkOwner(getById(clazz.getCourseId()));
        for (Long userId : userIds) {
            Long exists = memberMapper.selectCount(Wrappers.lambdaQuery(ScjClassMember.class)
                .eq(ScjClassMember::getClassId, classId)
                .eq(ScjClassMember::getUserId, userId));
            if (exists != null && exists > 0) {
                continue;
            }
            ScjClassMember member = new ScjClassMember();
            member.setClassId(classId);
            member.setUserId(userId);
            member.setMemberRole(StringUtils.isBlank(role) ? "student" : role);
            member.setStatus("active");
            memberMapper.insert(member);
        }
    }

    public List<ScjClassMember> listMembers(Long classId) {
        return memberMapper.selectList(Wrappers.lambdaQuery(ScjClassMember.class)
            .eq(ScjClassMember::getClassId, classId)
            .orderByAsc(ScjClassMember::getId));
    }

    public ScjClazz getClass(Long classId) {
        ScjClazz clazz = classMapper.selectById(classId);
        if (clazz == null) {
            throw new ServiceException("班级不存在");
        }
        return clazz;
    }

    public List<Long> myClassIds(Long userId) {
        return memberMapper.selectList(Wrappers.lambdaQuery(ScjClassMember.class)
                .eq(ScjClassMember::getUserId, userId)
                .eq(ScjClassMember::getStatus, "active"))
            .stream()
            .map(ScjClassMember::getClassId)
            .distinct()
            .toList();
    }

    /**
     * 教师所授课程下的全部班级（用于活动/考试等教师端下拉，学生成员关系里查不到教师）。
     */
    public List<Long> myTaughtClassIds(Long userId) {
        List<Long> courseIds = courseMapper.selectList(Wrappers.lambdaQuery(ScjCourse.class)
                .eq(ScjCourse::getTeacherId, userId))
            .stream().map(ScjCourse::getId).toList();
        if (courseIds.isEmpty()) {
            return List.of();
        }
        return classMapper.selectList(Wrappers.lambdaQuery(ScjClazz.class)
                .in(ScjClazz::getCourseId, courseIds))
            .stream().map(ScjClazz::getId).distinct().toList();
    }

    public boolean isMember(Long classId, Long userId) {
        Long count = memberMapper.selectCount(Wrappers.lambdaQuery(ScjClassMember.class)
            .eq(ScjClassMember::getClassId, classId)
            .eq(ScjClassMember::getUserId, userId)
            .eq(ScjClassMember::getStatus, "active"));
        return count != null && count > 0;
    }

    public boolean isClassTeacher(Long classId, Long userId) {
        ScjClazz clazz = classMapper.selectById(classId);
        if (clazz == null) {
            return false;
        }
        ScjCourse course = courseMapper.selectById(clazz.getCourseId());
        return course != null && userId.equals(course.getTeacherId());
    }

    public void checkOwner(ScjCourse course) {
        if (!LoginHelper.isSuperAdmin() && !LoginHelper.getUserId().equals(course.getTeacherId())) {
            throw new ServiceException("无权操作该课程");
        }
    }

    /**
     * 课程可见性：管理员、任课教师、或该课程任一教学班的学生。
     */
    public void requireCourseVisible(Long courseId) {
        ScjCourse course = getById(courseId);
        if (LoginHelper.isSuperAdmin() || LoginHelper.getUserId().equals(course.getTeacherId())) {
            return;
        }
        List<Long> classIds = myClassIds(LoginHelper.getUserId());
        if (!classIds.isEmpty()) {
            Long count = classMapper.selectCount(Wrappers.lambdaQuery(ScjClazz.class)
                .in(ScjClazz::getId, classIds)
                .eq(ScjClazz::getCourseId, courseId));
            if (count != null && count > 0) {
                return;
            }
        }
        throw new ServiceException("无权查看该课程");
    }

    /**
     * 教学班可见性：管理员、任课教师或本班学生（不含加入码之外的敏感信息展示）。
     */
    public void requireClassVisible(Long classId) {
        ScjClazz clazz = getClass(classId);
        ScjCourse course = getById(clazz.getCourseId());
        if (LoginHelper.isSuperAdmin() || LoginHelper.getUserId().equals(course.getTeacherId())) {
            return;
        }
        if (!isMember(classId, LoginHelper.getUserId())) {
            throw new ServiceException("无权查看该教学班");
        }
    }

    public void requireClassTeacher(Long classId) {
        ScjClazz clazz = getClass(classId);
        checkOwner(getById(clazz.getCourseId()));
    }
}
