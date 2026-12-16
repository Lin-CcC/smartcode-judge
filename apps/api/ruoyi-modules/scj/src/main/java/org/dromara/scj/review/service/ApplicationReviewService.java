package org.dromara.scj.review.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.service.ConfigService;
import org.dromara.common.core.service.DeptService;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.register.domain.ScjUserApplication;
import org.dromara.scj.register.mapper.ScjUserApplicationMapper;
import org.dromara.scj.register.support.RegisterRules;
import org.dromara.scj.review.domain.bo.ReviewBo;
import org.dromara.scj.stats.support.DeptScope;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 审核队列：院系管理员只看本院系（含下级）与未填院系的申请，超管看全量。
 */
@Service
@RequiredArgsConstructor
public class ApplicationReviewService {

    private static final int DEFAULT_VALID_DAYS = 30;

    private final ScjUserApplicationMapper applicationMapper;
    private final ApplicationApprover approver;
    private final DeptService deptService;
    private final ConfigService configService;

    public TableDataInfo<ScjUserApplication> list(String status, Long deptId, String keyword,
                                                  int pageNum, int pageSize) {
        applicationMapper.expireStale(validDays());
        LambdaQueryWrapper<ScjUserApplication> lqw = scope()
            .eq(StringUtils.isNotBlank(status), ScjUserApplication::getStatus, status)
            .eq(deptId != null, ScjUserApplication::getDeptId, deptId)
            .and(StringUtils.isNotBlank(keyword), w -> w
                .like(ScjUserApplication::getUserName, keyword)
                .or().like(ScjUserApplication::getNickName, keyword)
                .or().like(ScjUserApplication::getStaffNo, keyword))
            .orderByDesc(ScjUserApplication::getId);
        int size = pageSize <= 0 ? 20 : Math.min(pageSize, 100);
        Page<ScjUserApplication> page = applicationMapper.selectPage(new Page<>(Math.max(pageNum, 1), size), lqw);
        page.getRecords().forEach(row -> row.setPasswordHash(null));
        return TableDataInfo.build(page);
    }

    public Long approve(Long id) {
        // 先独立事务落「已过期」标记，再见审核人身份走建号事务
        approver.expireIfStale(id);
        return approver.approve(id, LoginHelper.getUserId(), LoginHelper.getDeptId());
    }

    public void reject(Long id, String note) {
        approver.reject(id, note, LoginHelper.getUserId());
    }

    /**
     * 单事务逐条处理：已处理的条目失败但不回滚整批，返回每条结果供页面逐行标红。
     */
    public List<Map<String, Object>> batch(ReviewBo bo) {
        boolean approve = "approve".equals(bo.getAction());
        boolean reject = "reject".equals(bo.getAction());
        if (!approve && !reject) {
            throw new ServiceException("动作只能是 approve 或 reject");
        }
        if (reject && !RegisterRules.rejectNoteValid(bo.getNote())) {
            throw new ServiceException("驳回理由至少 4 个字");
        }
        List<Map<String, Object>> results = new ArrayList<>(bo.getIds().size());
        for (Long id : bo.getIds()) {
            Map<String, Object> row = new LinkedHashMap<>(3);
            row.put("id", id);
            try {
                if (approve) {
                    row.put("userId", approve(id));
                } else {
                    reject(id, bo.getNote());
                }
                row.put("ok", true);
            } catch (ServiceException e) {
                row.put("ok", false);
                row.put("message", e.getMessage());
            }
            results.add(row);
        }
        return results;
    }

    public long pendingCount() {
        Long count = applicationMapper.selectCount(scope().eq(ScjUserApplication::getStatus, "pending"));
        return count == null ? 0 : count;
    }

    private LambdaQueryWrapper<ScjUserApplication> scope() {
        LambdaQueryWrapper<ScjUserApplication> lqw = Wrappers.lambdaQuery(ScjUserApplication.class);
        if (LoginHelper.isSuperAdmin()) {
            return lqw;
        }
        Set<Long> visible = DeptScope.visibleDeptIds(LoginHelper.getDeptId(), deptService.selectDeptsByList());
        if (visible.isEmpty()) {
            return lqw.eq(ScjUserApplication::getId, -1L);
        }
        return lqw.and(w -> w.isNull(ScjUserApplication::getDeptId)
            .or().in(ScjUserApplication::getDeptId, visible));
    }

    private int validDays() {
        Integer days = configService.getConfigInt("scj.register.apply-valid-days");
        return days == null || days <= 0 ? DEFAULT_VALID_DAYS : days;
    }
}
