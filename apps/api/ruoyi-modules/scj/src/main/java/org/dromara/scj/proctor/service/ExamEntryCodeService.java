package org.dromara.scj.proctor.service;

import cn.hutool.crypto.digest.BCrypt;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.service.UserService;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.service.ActivityService;
import org.dromara.scj.exam.domain.ScjExamSeat;
import org.dromara.scj.exam.domain.ScjExamSession;
import org.dromara.scj.exam.service.ExamService;
import org.dromara.scj.proctor.domain.ScjExamEntryCode;
import org.dromara.scj.proctor.mapper.ScjExamEntryCodeMapper;
import org.dromara.scj.proctor.support.ExamClientPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 考前一次性密码：按座位逐人生成，明文只在生成时返回一次。
 */
@Service
@RequiredArgsConstructor
public class ExamEntryCodeService {

    private final ScjExamEntryCodeMapper entryCodeMapper;
    private final ExamService examService;
    private final ActivityService activityService;
    private final UserService userService;

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> generate(Long sessionId, boolean reissue) {
        ScjExamSession session = examService.getSession(sessionId);
        ScjActivity activity = activityService.getById(session.getActivityId());
        activityService.requireTeacher(activity);
        if (!"published".equals(session.getStatus())) {
            throw new ServiceException("请先发布场次，再生成考试密码");
        }
        List<ScjExamSeat> seats = examService.listSeats(sessionId);
        if (seats.isEmpty()) {
            throw new ServiceException("该场次还没有座位，请先完成分座");
        }
        Map<Long, ScjExamEntryCode> existing = new HashMap<>();
        for (ScjExamEntryCode row : entryCodeMapper.selectList(Wrappers.lambdaQuery(ScjExamEntryCode.class)
            .eq(ScjExamEntryCode::getSessionId, sessionId))) {
            existing.put(row.getUserId(), row);
        }
        Date now = new Date();
        Date expiresAt = session.getEndAt();
        Long issuedBy = LoginHelper.getUserId();
        Set<String> plaintexts = new HashSet<>();
        List<Map<String, Object>> codes = new ArrayList<>();
        int created = 0;
        for (ScjExamSeat seat : seats) {
            ScjExamEntryCode row = existing.get(seat.getUserId());
            if (!reissue && row != null) {
                continue;
            }
            String plaintext = nextCode(plaintexts);
            if (row == null) {
                row = new ScjExamEntryCode();
                row.setSessionId(sessionId);
                row.setActivityId(session.getActivityId());
                row.setUserId(seat.getUserId());
                row.setCodeHash(BCrypt.hashpw(plaintext));
                row.setStatus("active");
                row.setAttempts(0);
                row.setIssuedBy(issuedBy);
                row.setIssuedAt(now);
                row.setExpiresAt(expiresAt);
                entryCodeMapper.insert(row);
            } else {
                entryCodeMapper.update(null, Wrappers.lambdaUpdate(ScjExamEntryCode.class)
                    .eq(ScjExamEntryCode::getId, row.getId())
                    .set(ScjExamEntryCode::getCodeHash, BCrypt.hashpw(plaintext))
                    .set(ScjExamEntryCode::getStatus, "active")
                    .set(ScjExamEntryCode::getAttempts, 0)
                    .set(ScjExamEntryCode::getIssuedBy, issuedBy)
                    .set(ScjExamEntryCode::getIssuedAt, now)
                    .set(ScjExamEntryCode::getUsedAt, null)
                    .set(ScjExamEntryCode::getExpiresAt, expiresAt));
            }
            created++;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("userId", seat.getUserId());
            item.put("studentName", nickname(seat.getUserId()));
            item.put("seatNo", seat.getSeatNo());
            item.put("ticketNo", seat.getTicketNo());
            item.put("code", plaintext);
            item.put("expiresAt", expiresAt);
            codes.add(item);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("created", created);
        data.put("total", seats.size());
        data.put("codes", codes);
        data.put("warning", created == 0
            ? "本场密码已全部生成，明文不可再次查看；如需重新发放请选择重置，旧密码将立即失效"
            : "密码仅显示一次，请打印或密封发放；系统不提供二次查看");
        return data;
    }

    public List<Map<String, Object>> list(Long sessionId) {
        ScjExamSession session = examService.getSession(sessionId);
        ScjActivity activity = activityService.getById(session.getActivityId());
        activityService.requireTeacher(activity);
        Map<Long, ScjExamSeat> seats = new HashMap<>();
        for (ScjExamSeat seat : examService.listSeats(sessionId)) {
            seats.put(seat.getUserId(), seat);
        }
        Date now = new Date();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ScjExamEntryCode code : entryCodeMapper.selectList(Wrappers.lambdaQuery(ScjExamEntryCode.class)
            .eq(ScjExamEntryCode::getSessionId, sessionId)
            .orderByAsc(ScjExamEntryCode::getId))) {
            ScjExamSeat seat = seats.get(code.getUserId());
            String status = code.getStatus();
            if ("active".equals(status) && code.getExpiresAt() != null && code.getExpiresAt().before(now)) {
                status = "expired";
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("userId", code.getUserId());
            item.put("studentName", nickname(code.getUserId()));
            item.put("seatNo", seat == null ? "" : seat.getSeatNo());
            item.put("ticketNo", seat == null ? "" : seat.getTicketNo());
            item.put("status", status);
            item.put("attempts", code.getAttempts());
            item.put("issuedAt", code.getIssuedAt());
            item.put("usedAt", code.getUsedAt());
            item.put("expiresAt", code.getExpiresAt());
            rows.add(item);
        }
        return rows;
    }

    private String nextCode(Set<String> used) {
        for (int i = 0; i < 10; i++) {
            String code = ExamClientPolicy.generateEntryCode();
            if (used.add(code)) {
                return code;
            }
        }
        throw new ServiceException("生成考试密码失败，请重试");
    }

    private String nickname(Long userId) {
        String name = userService.selectNicknameById(userId);
        return StringUtils.isBlank(name) ? "考生" : name;
    }
}
