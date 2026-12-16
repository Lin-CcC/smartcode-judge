package org.dromara.scj.register.service;

import cn.hutool.captcha.generator.RandomGenerator;
import cn.hutool.core.util.IdUtil;
import cn.hutool.crypto.digest.BCrypt;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.constant.Constants;
import org.dromara.common.core.constant.GlobalConstants;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.service.ConfigService;
import org.dromara.common.core.utils.ServletUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.common.web.core.WaveAndCircleCaptcha;
import org.dromara.scj.invite.domain.ScjInviteCode;
import org.dromara.scj.invite.mapper.ScjInviteCodeMapper;
import org.dromara.scj.register.domain.ScjUserApplication;
import org.dromara.scj.register.domain.bo.ApplyBo;
import org.dromara.scj.register.domain.vo.ApplyStatusVo;
import org.dromara.scj.register.mapper.ScjUserApplicationMapper;
import org.dromara.scj.register.support.RegisterRules;
import org.dromara.scj.review.service.ApplicationApprover;
import org.dromara.system.service.ISysUserService;
import org.redisson.api.RateType;
import org.springframework.stereotype.Service;

import java.awt.Font;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 教师自助注册（spec §5.3）：验证码恒开 + 按 IP 限流 + 唯一性预检，通过后才有账号。
 */
@Service
@RequiredArgsConstructor
public class RegisterService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final int DEFAULT_IP_LIMIT = 5;

    private final ScjUserApplicationMapper applicationMapper;
    private final ScjInviteCodeMapper inviteCodeMapper;
    private final ISysUserService userService;
    private final ApplicationApprover approver;
    private final ConfigService configService;

    public boolean enabled() {
        Boolean enabled = configService.getConfigBool("scj.register.enabled");
        return enabled == null || enabled;
    }

    /** 注册页验证码：不受全局 captcha 开关影响，注册场景恒开。 */
    public Map<String, String> captcha() {
        String ip = ServletUtils.getClientIP();
        if (RedisUtils.rateLimiter("scj:rl:register:captcha:" + ip, RateType.OVERALL, 20, 60) == -1) {
            throw new ServiceException("验证码请求过于频繁，请稍后再试");
        }
        String uuid = IdUtil.simpleUUID();
        WaveAndCircleCaptcha captcha = new WaveAndCircleCaptcha(160, 60);
        captcha.setFont(new Font("Arial", Font.BOLD, 45));
        captcha.setGenerator(new RandomGenerator(4));
        captcha.createCode();
        RedisUtils.setCacheObject(GlobalConstants.CAPTCHA_CODE_KEY + uuid, captcha.getCode(),
            Duration.ofMinutes(Constants.CAPTCHA_EXPIRATION));
        Map<String, String> body = new LinkedHashMap<>(2);
        body.put("uuid", uuid);
        body.put("img", captcha.getImageBase64());
        return body;
    }

    public Map<String, String> submit(ApplyBo bo, HttpServletRequest request) {
        if (!enabled()) {
            throw new ServiceException("教师自助注册已关闭，请联系院系管理员建号");
        }
        String ip = ServletUtils.getClientIP();
        int limit = ipLimit();
        if (RedisUtils.rateLimiter("scj:rl:register:ip:" + ip, RateType.OVERALL, limit, 3600) == -1) {
            throw new ServiceException("同一 IP 每小时最多提交 " + limit + " 次注册申请");
        }
        validateCaptcha(bo.getCode(), bo.getUuid());
        if (StringUtils.isBlank(bo.getPhonenumber()) && StringUtils.isBlank(bo.getEmail())) {
            throw new ServiceException("手机号与邮箱至少填写一项");
        }
        if (userService.selectUserByUserName(bo.getUserName()) != null) {
            throw new ServiceException("登录名已被占用");
        }
        Long inFlight = applicationMapper.selectCount(Wrappers.lambdaQuery(ScjUserApplication.class)
            .eq(ScjUserApplication::getUserName, bo.getUserName())
            .eq(ScjUserApplication::getStatus, "pending"));
        if (inFlight != null && inFlight > 0) {
            throw new ServiceException("该登录名已有在途申请，请用单号查询进度");
        }
        Long staffInFlight = applicationMapper.selectCount(Wrappers.lambdaQuery(ScjUserApplication.class)
            .eq(ScjUserApplication::getStaffNo, bo.getStaffNo())
            .eq(ScjUserApplication::getStatus, "pending"));
        if (staffInFlight != null && staffInFlight > 0) {
            throw new ServiceException("该工号已有在途申请，请用单号查询进度");
        }

        ScjInviteCode invite = null;
        if (StringUtils.isNotBlank(bo.getInviteCode())) {
            invite = inviteCodeMapper.selectOne(Wrappers.lambdaQuery(ScjInviteCode.class)
                .eq(ScjInviteCode::getCode, bo.getInviteCode().trim()));
            if (invite == null || !RegisterRules.inviteUsable(invite.getStatus(), toLocal(invite.getValidUntil()),
                invite.getUsedCount(), invite.getMaxUses(), LocalDateTime.now())) {
                throw new ServiceException("邀请码不可用");
            }
        }

        ScjUserApplication application = new ScjUserApplication();
        application.setApplyNo(nextApplyNo());
        application.setUserName(bo.getUserName().trim());
        application.setNickName(bo.getNickName().trim());
        application.setStaffNo(bo.getStaffNo().trim());
        application.setPhonenumber(StringUtils.trimToNull(bo.getPhonenumber()));
        application.setEmail(StringUtils.trimToNull(bo.getEmail()));
        application.setDeptId(bo.getDeptId());
        application.setTitleInfo(StringUtils.trimToNull(bo.getTitleInfo()));
        application.setPasswordHash(BCrypt.hashpw(bo.getPassword()));
        application.setInviteCodeId(invite == null ? null : invite.getId());
        application.setStatus("pending");
        application.setIp(ip);
        application.setUa(StringUtils.left(request.getHeader("User-Agent"), 255));
        applicationMapper.insert(application);

        String status = "pending";
        if (invite != null && autoApprove()) {
            try {
                approver.approve(application.getId(), null, null);
                status = "approved";
            } catch (ServiceException e) {
                // 自动通过失败（例如并发下邀请码被抢满）不让申请丢失：留在待审队列，由管理员处理
                status = "pending";
            }
        }
        Map<String, String> body = new LinkedHashMap<>(2);
        body.put("applyNo", application.getApplyNo());
        body.put("status", status);
        return body;
    }

    public ApplyStatusVo status(String applyNo, String staffNoTail) {
        if (StringUtils.isBlank(staffNoTail) || staffNoTail.trim().length() < 4) {
            throw new ServiceException("请填写工号后四位");
        }
        ScjUserApplication application = applicationMapper.selectOne(Wrappers.lambdaQuery(ScjUserApplication.class)
            .eq(ScjUserApplication::getApplyNo, applyNo));
        String tail = staffNoTail.trim();
        if (application == null || application.getStaffNo() == null || !application.getStaffNo().endsWith(tail)) {
            // 单号与工号不匹配时统一文案，不区分"单号不存在"和"工号不对"，避免被拿来枚举单号
            throw new ServiceException("单号与工号后四位不匹配");
        }
        ApplyStatusVo vo = new ApplyStatusVo();
        vo.setApplyNo(application.getApplyNo());
        vo.setStatus(application.getStatus());
        vo.setNickName(application.getNickName());
        vo.setReviewTime(application.getReviewTime());
        vo.setReviewNote("rejected".equals(application.getStatus()) ? application.getReviewNote() : null);
        vo.setActivated("activated".equals(application.getStatus()));
        return vo;
    }

    private void validateCaptcha(String code, String uuid) {
        String key = GlobalConstants.CAPTCHA_CODE_KEY + StringUtils.blankToDefault(uuid, "");
        String expected = RedisUtils.getCacheObject(key);
        RedisUtils.deleteObject(key);
        if (expected == null) {
            throw new ServiceException("验证码已过期，请刷新后重试");
        }
        if (!StringUtils.equalsIgnoreCase(code == null ? null : code.trim(), expected)) {
            throw new ServiceException("验证码错误");
        }
    }

    private String nextApplyNo() {
        String day = LocalDate.now().format(DAY);
        String key = "scj:reg:seq:" + day;
        long seq = RedisUtils.incrAtomicValue(key);
        if (seq == 1) {
            RedisUtils.expire(key, Duration.ofDays(2));
        }
        return "RA" + day + "-" + String.format("%04d", seq);
    }

    private boolean autoApprove() {
        Boolean flag = configService.getConfigBool("scj.register.invite-auto-approve");
        return flag == null || flag;
    }

    private int ipLimit() {
        Integer limit = configService.getConfigInt("scj.register.ip-apply-limit");
        return limit == null || limit <= 0 ? DEFAULT_IP_LIMIT : limit;
    }

    private LocalDateTime toLocal(java.util.Date value) {
        return value == null ? null : value.toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime();
    }
}
