package org.dromara.scj.invite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.invite.domain.ScjInviteCode;
import org.dromara.scj.invite.domain.bo.InviteCodeBo;
import org.dromara.scj.invite.mapper.ScjInviteCodeMapper;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;

/**
 * 院系邀请码的生成与吊销。使用次数只在审核通过时原子递增（见 ScjInviteCodeMapper.consume）。
 */
@Service
@RequiredArgsConstructor
public class InviteCodeService {

    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ScjInviteCodeMapper inviteCodeMapper;

    public TableDataInfo<ScjInviteCode> list(String status, Long deptId, int pageNum, int pageSize) {
        LambdaQueryWrapper<ScjInviteCode> lqw = Wrappers.lambdaQuery(ScjInviteCode.class)
            .eq(StringUtils.isNotBlank(status), ScjInviteCode::getStatus, status)
            .eq(deptId != null, ScjInviteCode::getDeptId, deptId)
            .orderByDesc(ScjInviteCode::getId);
        int size = pageSize <= 0 ? 20 : Math.min(pageSize, 100);
        return TableDataInfo.build(inviteCodeMapper.selectPage(new Page<>(Math.max(pageNum, 1), size), lqw));
    }

    public ScjInviteCode create(InviteCodeBo bo) {
        ScjInviteCode invite = new ScjInviteCode();
        invite.setCode(StringUtils.isBlank(bo.getCode()) ? generateCode() : bo.getCode().trim());
        if (inviteCodeMapper.selectCount(Wrappers.lambdaQuery(ScjInviteCode.class)
            .eq(ScjInviteCode::getCode, invite.getCode())) > 0) {
            throw new ServiceException("邀请码已存在");
        }
        invite.setRoleKey(StringUtils.isBlank(bo.getRoleKey()) ? "scj_teacher" : bo.getRoleKey());
        invite.setDeptId(bo.getDeptId() == null ? LoginHelper.getDeptId() : bo.getDeptId());
        invite.setMaxUses(bo.getMaxUses() == null ? 1 : bo.getMaxUses());
        invite.setUsedCount(0);
        invite.setValidUntil(bo.getValidUntil());
        invite.setStatus("active");
        invite.setCreatorId(LoginHelper.getUserId());
        invite.setRemark(bo.getRemark());
        inviteCodeMapper.insert(invite);
        return invite;
    }

    /** 吊销是单向的：已吊销的码再吊销直接报错，避免把管理员误操作读成成功。 */
    public void revoke(Long id) {
        ScjInviteCode invite = inviteCodeMapper.selectById(id);
        if (invite == null) {
            throw new ServiceException("邀请码不存在");
        }
        if ("revoked".equals(invite.getStatus())) {
            throw new ServiceException("邀请码已吊销");
        }
        invite.setStatus("revoked");
        inviteCodeMapper.updateById(invite);
    }

    private String generateCode() {
        StringBuilder sb = new StringBuilder("INV");
        for (int i = 0; i < 8; i++) {
            sb.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}
