package org.dromara.scj.exam.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.course.domain.ScjClassMember;
import org.dromara.scj.exam.domain.ScjExamInvigilator;
import org.dromara.scj.exam.domain.ScjExamRoom;
import org.dromara.scj.exam.domain.ScjExamSeat;
import org.dromara.scj.exam.domain.ScjExamSession;
import org.dromara.scj.exam.mapper.ScjExamInvigilatorMapper;
import org.dromara.scj.exam.mapper.ScjExamRoomMapper;
import org.dromara.scj.exam.mapper.ScjExamSeatMapper;
import org.dromara.scj.exam.mapper.ScjExamSessionMapper;
import org.dromara.scj.exam.domain.ScjExamIncident;
import org.dromara.scj.exam.mapper.ScjExamIncidentMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 考试安排：考场、场次、自动分座与准考证、冲突校验、签到。
 */
@Service
@RequiredArgsConstructor
public class ExamService {

    /** 入场宽限：开考后 2 分钟内签到不算迟到（教师先发场次、学生随即签到，秒级差属正常入场） */
    private static final long LATE_GRACE_MS = 2 * 60 * 1000L;

    /** 签到开放窗口：开考前 30 分钟 */
    private static final long CHECKIN_OPEN_BEFORE_MS = 30 * 60 * 1000L;

    private final ScjExamRoomMapper roomMapper;
    private final ScjExamSessionMapper sessionMapper;
    private final ScjExamSeatMapper seatMapper;
    private final ScjExamInvigilatorMapper invigilatorMapper;
    private final ScjExamIncidentMapper incidentMapper;
    private final org.dromara.scj.course.mapper.ScjClassMemberMapper classMemberMapper;

    public List<ScjExamRoom> listRooms() {
        return roomMapper.selectList(Wrappers.lambdaQuery(ScjExamRoom.class)
            .orderByAsc(ScjExamRoom::getBuilding).orderByAsc(ScjExamRoom::getRoomNo));
    }

    public ScjExamRoom createRoom(ScjExamRoom room) {
        if (StringUtils.isBlank(room.getBuilding()) || StringUtils.isBlank(room.getRoomNo())) {
            throw new ServiceException("教学楼与考场号不能为空");
        }
        if (room.getCapacity() == null || room.getCapacity() <= 0) {
            throw new ServiceException("考场容量必须大于 0");
        }
        Long dup = roomMapper.selectCount(Wrappers.lambdaQuery(ScjExamRoom.class)
            .eq(ScjExamRoom::getBuilding, room.getBuilding())
            .eq(ScjExamRoom::getRoomNo, room.getRoomNo()));
        if (dup != null && dup > 0) {
            throw new ServiceException("该考场已存在");
        }
        room.setId(null);
        room.setStatus("active");
        roomMapper.insert(room);
        return room;
    }

    public List<ScjExamSession> listSessions(Long activityId) {
        return sessionMapper.selectList(Wrappers.lambdaQuery(ScjExamSession.class)
            .eq(activityId != null, ScjExamSession::getActivityId, activityId)
            .orderByDesc(ScjExamSession::getId));
    }

    public ScjExamSession getSession(Long id) {
        ScjExamSession session = sessionMapper.selectById(id);
        if (session == null) {
            throw new ServiceException("场次不存在");
        }
        return session;
    }

    @Transactional(rollbackFor = Exception.class)
    public ScjExamSession createSession(ScjActivity activity, Long classId, Long roomId, Date startAt, Date endAt, Integer durationMin) {
        ScjExamRoom room = roomMapper.selectById(roomId);
        if (room == null) {
            throw new ServiceException("考场不存在");
        }
        if (startAt == null || endAt == null || !startAt.before(endAt)) {
            throw new ServiceException("场次开始时间必须早于结束时间");
        }
        ScjExamSession session = new ScjExamSession();
        session.setActivityId(activity.getId());
        session.setClassId(classId == null ? activity.getClassId() : classId);
        session.setRoomId(roomId);
        session.setStartAt(startAt);
        session.setEndAt(endAt);
        session.setDurationMin(durationMin == null ? activity.getDurationMin() : durationMin);
        if (session.getDurationMin() == null) {
            session.setDurationMin(120);
        }
        session.setCapacity(room.getCapacity());
        session.setStatus("draft");
        sessionMapper.insert(session);
        return session;
    }

    /**
     * 冲突校验：考场时间重叠、班级学生被排进重叠场次、监考员时间重叠、人数超容量。
     */
    public List<String> conflicts(ScjExamSession session) {
        return conflicts(session, false);
    }

    /**
     * 排考冲突检查。
     *
     * <p>{@code publishedOnly=true} 用于发布前的硬闸门：只有已发布的场次才会真正发生，
     * 草稿不参与阻塞。实测教训：分座发生在发布之前，若把草稿也算冲突，一个被放弃的草稿
     * 会永久锁死这批学生的所有重叠排考，而报错只给出场次号，教师无从下手。
     *
     * <p>{@code publishedOnly=false} 用于教师自查提醒，草稿也提示，便于发现重复排考意图。
     */
    public List<String> conflicts(ScjExamSession session, boolean publishedOnly) {
        List<String> problems = new ArrayList<>();
        List<ScjExamSession> overlapping = sessionMapper.selectList(Wrappers.lambdaQuery(ScjExamSession.class)
            .eq(ScjExamSession::getRoomId, session.getRoomId())
            .ne(ScjExamSession::getId, session.getId())
            .ne(ScjExamSession::getStatus, "closed")
            .eq(publishedOnly, ScjExamSession::getStatus, "published")
            .lt(ScjExamSession::getStartAt, session.getEndAt())
            .gt(ScjExamSession::getEndAt, session.getStartAt()));
        if (!overlapping.isEmpty()) {
            problems.add("考场在该时段已被场次 " + overlapping.stream().map(s -> String.valueOf(s.getId())).toList() + " 占用");
        }
        Long seats = seatMapper.selectCount(Wrappers.lambdaQuery(ScjExamSeat.class)
            .eq(ScjExamSeat::getSessionId, session.getId()));
        int assigned = seats == null ? 0 : seats.intValue();
        if (assigned > session.getCapacity()) {
            problems.add("已排 " + assigned + " 人，超过考场容量 " + session.getCapacity());
        }
        List<Long> userIds = seatMapper.selectList(Wrappers.lambdaQuery(ScjExamSeat.class)
                .eq(ScjExamSeat::getSessionId, session.getId()))
            .stream().map(ScjExamSeat::getUserId).toList();
        if (!userIds.isEmpty()) {
            List<ScjExamSeat> elsewhere = seatMapper.selectList(Wrappers.lambdaQuery(ScjExamSeat.class)
                .in(ScjExamSeat::getUserId, userIds)
                .ne(ScjExamSeat::getSessionId, session.getId()));
            List<Long> otherSessions = elsewhere.stream().map(ScjExamSeat::getSessionId).distinct().toList();
            for (Long otherId : otherSessions) {
                ScjExamSession other = sessionMapper.selectById(otherId);
                if (other == null || "closed".equals(other.getStatus())) {
                    continue;
                }
                if (publishedOnly && !"published".equals(other.getStatus())) {
                    continue;
                }
                boolean timeClash = other.getStartAt().before(session.getEndAt()) && other.getEndAt().after(session.getStartAt());
                if (timeClash) {
                    problems.add("有考生同时被排在时间重叠的场次 " + otherId);
                    break;
                }
            }
        }
        List<Long> invigilators = invigilatorMapper.selectList(Wrappers.lambdaQuery(ScjExamInvigilator.class)
                .eq(ScjExamInvigilator::getSessionId, session.getId()))
            .stream().map(ScjExamInvigilator::getUserId).toList();
        if (!invigilators.isEmpty()) {
            List<ScjExamInvigilator> clash = invigilatorMapper.selectList(Wrappers.lambdaQuery(ScjExamInvigilator.class)
                .in(ScjExamInvigilator::getUserId, invigilators)
                .ne(ScjExamInvigilator::getSessionId, session.getId()));
            for (ScjExamInvigilator other : clash) {
                ScjExamSession otherSession = sessionMapper.selectById(other.getSessionId());
                if (otherSession == null || "closed".equals(otherSession.getStatus())) {
                    continue;
                }
                if (otherSession.getStartAt().before(session.getEndAt()) && otherSession.getEndAt().after(session.getStartAt())) {
                    problems.add("监考员 " + other.getUserId() + " 在时间重叠的场次 " + other.getSessionId() + " 已有任务");
                    break;
                }
            }
        }
        return problems;
    }

    /**
     * 自动分座：按班级学生名单顺序分配 A01、A02…，准考证号 = 日期 + 场次号 + 序号。
     */
    @Transactional(rollbackFor = Exception.class)
    public int assignSeats(ScjExamSession session) {
        if (session.getClassId() == null) {
            throw new ServiceException("场次未绑定教学班，无法分座");
        }
        List<Long> students = classMemberMapper.selectList(Wrappers.lambdaQuery(ScjClassMember.class)
                .eq(ScjClassMember::getClassId, session.getClassId())
                .eq(ScjClassMember::getMemberRole, "student"))
            .stream().map(ScjClassMember::getUserId).sorted().toList();
        if (students.size() > session.getCapacity()) {
            throw new ServiceException("班级人数 " + students.size() + " 超过考场容量 " + session.getCapacity());
        }
        // 重复分座必须就地更新：逻辑删除再插入会撞 (session_id, user_id) 唯一键。
        // 先物理删除离班考生，再把保留行改成临时座位号，避免重排时 (session_id, seat_no) 互撞。
        List<ScjExamSeat> existing = seatMapper.selectList(Wrappers.lambdaQuery(ScjExamSeat.class)
            .eq(ScjExamSeat::getSessionId, session.getId()));
        Map<Long, ScjExamSeat> byUser = new HashMap<>();
        for (ScjExamSeat seat : existing) {
            byUser.put(seat.getUserId(), seat);
        }
        Set<Long> keep = new HashSet<>(students);
        for (ScjExamSeat seat : existing) {
            if (!keep.contains(seat.getUserId())) {
                seatMapper.deleteByIdPhysical(seat.getId());
            } else {
                seat.setSeatNo("T" + seat.getId());
                seat.setTicketNo("T" + seat.getId());
                seatMapper.updateById(seat);
            }
        }
        String datePart = new SimpleDateFormat("yyyyMMdd").format(session.getStartAt());
        int index = 1;
        for (Long userId : students) {
            ScjExamSeat seat = byUser.get(userId);
            boolean created = seat == null;
            if (created) {
                seat = new ScjExamSeat();
                seat.setSessionId(session.getId());
                seat.setUserId(userId);
                seat.setStatus("assigned");
            }
            seat.setSeatNo(String.format("A%02d", index));
            seat.setTicketNo(datePart + "-" + session.getId() + "-" + String.format("%03d", index));
            if (created) {
                seatMapper.insert(seat);
            } else {
                seatMapper.updateById(seat);
            }
            index++;
        }
        return students.size();
    }

    @Transactional(rollbackFor = Exception.class)
    public ScjExamSession publish(Long sessionId) {
        ScjExamSession session = getSession(sessionId);
        List<String> problems = conflicts(session, true);
        if (!problems.isEmpty()) {
            throw new ServiceException("排考冲突：" + String.join("；", problems));
        }
        Long seats = seatMapper.selectCount(Wrappers.lambdaQuery(ScjExamSeat.class)
            .eq(ScjExamSeat::getSessionId, sessionId));
        if (seats == null || seats == 0) {
            // 分座数为 0 有两种原因：教师还没点分座，或班级里还没有学生。
            // 只说"请先完成分座"会让教师在空班里反复点分座而找不到原因。
            Long students = session.getClassId() == null ? 0L : classMemberMapper.selectCount(
                Wrappers.lambdaQuery(ScjClassMember.class)
                    .eq(ScjClassMember::getClassId, session.getClassId())
                    .eq(ScjClassMember::getMemberRole, "student"));
            throw new ServiceException(students == null || students == 0
                ? "该教学班还没有学生，请先让学生凭加入码入班后再分座发布"
                : "请先完成分座");
        }
        session.setStatus("published");
        session.setPublishedAt(new Date());
        sessionMapper.updateById(session);
        return session;
    }

    /**
     * 关闭（归档）场次：关闭后不再参与冲突校验，也不允许新签到。
     */
    @Transactional(rollbackFor = Exception.class)
    public ScjExamSession close(Long sessionId) {
        ScjExamSession session = getSession(sessionId);
        session.setStatus("closed");
        sessionMapper.updateById(session);
        return session;
    }

    /**
     * 开关“必须经考试客户端授权入场”。只影响之后的开考请求，不追溯已开始的作答。
     */
    @Transactional(rollbackFor = Exception.class)
    public ScjExamSession setClientRequired(Long sessionId, boolean required) {
        ScjExamSession session = getSession(sessionId);
        session.setClientRequired(required ? "1" : "0");
        sessionMapper.updateById(session);
        return session;
    }

    public List<ScjExamSeat> listSeats(Long sessionId) {
        return seatMapper.selectList(Wrappers.lambdaQuery(ScjExamSeat.class)
            .eq(ScjExamSeat::getSessionId, sessionId)
            .orderByAsc(ScjExamSeat::getSeatNo));
    }

    public ScjExamSeat mySeat(Long sessionId, Long userId) {
        return seatMapper.selectOne(Wrappers.lambdaQuery(ScjExamSeat.class)
            .eq(ScjExamSeat::getSessionId, sessionId)
            .eq(ScjExamSeat::getUserId, userId));
    }

    public ScjExamSeat seatByTicket(String ticketNo) {
        return seatMapper.selectOne(Wrappers.lambdaQuery(ScjExamSeat.class).eq(ScjExamSeat::getTicketNo, ticketNo));
    }

    /**
     * 签到：本人扫码/输号，或监考员代为签到。
     */
    @Transactional(rollbackFor = Exception.class)
    public ScjExamSeat checkIn(Long sessionId, Long userId, boolean force) {
        ScjExamSeat seat = mySeat(sessionId, userId);
        if (seat == null) {
            throw new ServiceException("该考生不在此场次");
        }
        ScjExamSession session = getSession(sessionId);
        if ("closed".equals(session.getStatus())) {
            throw new ServiceException("场次已归档，无法签到");
        }
        if (!force) {
            if ("draft".equals(session.getStatus())) {
                throw new ServiceException("场次尚未发布，无法签到");
            }
            Date now = new Date();
            if (now.before(new Date(session.getStartAt().getTime() - CHECKIN_OPEN_BEFORE_MS))) {
                throw new ServiceException("签到尚未开放（开考前 30 分钟开放）");
            }
            if (now.after(session.getEndAt())) {
                throw new ServiceException("场次已结束，无法签到");
            }
        }
        // 幂等：重复扫码/刷新不重复写签到时间，也不重复记迟到异常
        if (seat.getCheckedInAt() != null) {
            return seat;
        }
        Date now = new Date();
        seat.setStatus("checked_in");
        seat.setCheckedInAt(now);
        seatMapper.updateById(seat);
        if (!force && now.after(new Date(session.getStartAt().getTime() + LATE_GRACE_MS))) {
            // 入场签到天然发生在开考时刻之后几秒（教师先发场次、学生再点签到），
            // 卡在开考后 1 秒就判迟到会把整间机房都标成异常，故给 2 分钟入场宽限。
            ScjExamIncident incident = new ScjExamIncident();
            incident.setSessionId(sessionId);
            incident.setActivityId(session.getActivityId());
            incident.setUserId(userId);
            incident.setType("late_checkin");
            incident.setLevel("warn");
            incident.setDetail("迟到签到");
            incident.setStatus("open");
            incidentMapper.insert(incident);
        }
        return seat;
    }

    public ScjExamInvigilator addInvigilator(Long sessionId, Long userId, String role) {
        ScjExamInvigilator exists = invigilatorMapper.selectOne(Wrappers.lambdaQuery(ScjExamInvigilator.class)
            .eq(ScjExamInvigilator::getSessionId, sessionId)
            .eq(ScjExamInvigilator::getUserId, userId));
        if (exists != null) {
            return exists;
        }
        ScjExamInvigilator record = new ScjExamInvigilator();
        record.setSessionId(sessionId);
        record.setUserId(userId);
        record.setRole(StringUtils.isBlank(role) ? "chief" : role);
        record.setStatus("assigned");
        invigilatorMapper.insert(record);
        return record;
    }

    public List<ScjExamInvigilator> listInvigilators(Long sessionId) {
        return invigilatorMapper.selectList(Wrappers.lambdaQuery(ScjExamInvigilator.class)
            .eq(ScjExamInvigilator::getSessionId, sessionId));
    }

    public List<ScjExamSession> sessionsOfUser(Long userId) {
        List<Long> sessionIds = seatMapper.selectList(Wrappers.lambdaQuery(ScjExamSeat.class)
                .eq(ScjExamSeat::getUserId, userId))
            .stream().map(ScjExamSeat::getSessionId).toList();
        if (sessionIds.isEmpty()) {
            return List.of();
        }
        return sessionMapper.selectList(Wrappers.lambdaQuery(ScjExamSession.class)
            .in(ScjExamSession::getId, sessionIds));
    }
}
