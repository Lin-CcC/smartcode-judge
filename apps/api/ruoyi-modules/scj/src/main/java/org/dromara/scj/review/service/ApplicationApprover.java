package org.dromara.scj.review.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.service.ConfigService;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.helper.DataPermissionHelper;
import org.dromara.scj.register.domain.ScjUserApplication;
import org.dromara.scj.register.mapper.ScjUserApplicationMapper;
import org.dromara.scj.register.support.RegisterRules;
import org.dromara.scj.invite.domain.ScjInviteCode;
import org.dromara.scj.invite.mapper.ScjInviteCodeMapper;
import org.dromara.system.domain.SysRole;
import org.dromara.system.domain.bo.SysUserBo;
import org.dromara.system.mapper.SysRoleMapper;
import org.dromara.system.service.ISysUserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;

/**
 * 单条审核事务的核心：建号、回填、邀请码计数、状态迁移在同一个事务里。
 *
 * <p>独立成 bean 是为了让批量审核逐条走独立事务——批量里一条失败不能回滚已通过的条目，
 * 也不能因为同一个类内部调用而绕过代理导致整批共用一个事务。
 */
@Service
@RequiredArgsConstructor
public class ApplicationApprover {

    private static final String DEFAULT_TEACHER_ROLE = "scj_teacher";
    private static final int DEFAULT_VALID_DAYS = 30;

    private final ScjUserApplicationMapper applicationMapper;
    private final ScjInviteCodeMapper inviteCodeMapper;
    private final ISysUserService userService;
    private final SysRoleMapper roleMapper;
    private final ConfigService configService;

    /**
     * 把超期的待审申请置为 expired 并单独提交。
     *
     * <p>必须走独立事务：审核事务里抛异常会把「已过期」这个标记一起回滚，
     * 结果申请永远停在 pending、每次审核都重算一次。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void expireIfStale(Long id) {
        ScjUserApplication application = applicationMapper.selectById(id);
        if (application == null || !RegisterRules.canReview(application.getStatus())) {
            return;
        }
        if (RegisterRules.expired(toLocal(application.getCreateTime()), LocalDateTime.now(), validDays())) {
            applicationMapper.markExpired(id);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public Long approve(Long id, Long reviewerId, Long reviewerDeptId) {
        ScjUserApplication application = applicationMapper.selectById(id);
        if (application == null) {
            throw new ServiceException("申请不存在");
        }
        if ("expired".equals(application.getStatus())) {
            throw new ServiceException("申请已超过有效期，不能通过");
        }
        if (!RegisterRules.canReview(application.getStatus())) {
            throw new ServiceException("该申请已处理：" + application.getStatus());
        }
        if (RegisterRules.expired(toLocal(application.getCreateTime()), LocalDateTime.now(), validDays())) {
            // 过期标记由 expireIfStale 在独立事务里落库；这里写会在 throw 时被回滚，所以只拒绝
            throw new ServiceException("申请已超过有效期，不能通过");
        }
        if (userService.selectUserByUserName(application.getUserName()) != null) {
            throw new ServiceException("登录名已被占用，无法建号");
        }

        SysUserBo user = new SysUserBo();
        user.setUserName(application.getUserName());
        user.setNickName(application.getNickName());
        user.setDeptId(RegisterRules.resolveDept(application.getDeptId(), reviewerDeptId));
        user.setPhonenumber(application.getPhonenumber());
        user.setEmail(application.getEmail());
        // 注册时存的就是 BCrypt 值，直接落库；不要在服务端再哈希一次
        user.setPassword(application.getPasswordHash());
        user.setStatus("0");
        user.setRemark("教师注册申请 " + application.getApplyNo());
        user.setRoleIds(new Long[]{roleIdOf(application)});
        // 院系管理员是「仅本人」数据权限，框架插入用户时会用它的可见范围校验角色，
        // 必然查不到 scj_teacher 而抛「没有权限访问角色的数据」。角色在这里由服务端规则定死
        // （邀请码 role_key 或默认 scj_teacher），不是调用方自由选择的，故本次插入忽略数据权限。
        DataPermissionHelper.ignore(() -> userService.insertUser(user));
        Long userId = user.getUserId();
        if (userId == null) {
            throw new ServiceException("建号失败");
        }

        if (applicationMapper.markApproved(id, reviewerId, userId) != 1) {
            throw new ServiceException("该申请已处理");
        }
        if (application.getInviteCodeId() != null && inviteCodeMapper.consume(application.getInviteCodeId()) != 1) {
            throw new ServiceException("邀请码已被抢满，无法自动通过");
        }
        return userId;
    }

    public void reject(Long id, String note, Long reviewerId) {
        if (!RegisterRules.rejectNoteValid(note)) {
            throw new ServiceException("驳回理由至少 4 个字");
        }
        ScjUserApplication application = applicationMapper.selectById(id);
        if (application == null) {
            throw new ServiceException("申请不存在");
        }
        if (!RegisterRules.canReview(application.getStatus())) {
            throw new ServiceException("该申请已处理：" + application.getStatus());
        }
        if (applicationMapper.markRejected(id, reviewerId, note.trim()) != 1) {
            throw new ServiceException("该申请已处理");
        }
    }

    private Long roleIdOf(ScjUserApplication application) {
        String roleKey = DEFAULT_TEACHER_ROLE;
        if (application.getInviteCodeId() != null) {
            ScjInviteCode invite = inviteCodeMapper.selectById(application.getInviteCodeId());
            if (invite != null && StringUtils.isNotBlank(invite.getRoleKey())) {
                roleKey = invite.getRoleKey();
            }
        }
        SysRole role = roleMapper.selectOne(Wrappers.lambdaQuery(SysRole.class)
            .eq(SysRole::getRoleKey, roleKey));
        if (role == null) {
            throw new ServiceException("角色不存在：" + roleKey);
        }
        return role.getRoleId();
    }

    private int validDays() {
        Integer days = configService.getConfigInt("scj.register.apply-valid-days");
        return days == null || days <= 0 ? DEFAULT_VALID_DAYS : days;
    }

    private LocalDateTime toLocal(Date value) {
        return value == null ? null : value.toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime();
    }
}
