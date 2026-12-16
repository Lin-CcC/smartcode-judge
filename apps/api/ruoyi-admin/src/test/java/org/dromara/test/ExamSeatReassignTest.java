package org.dromara.test;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.dromara.scj.course.domain.ScjClassMember;
import org.dromara.scj.course.mapper.ScjClassMemberMapper;
import org.dromara.scj.exam.domain.ScjExamIncident;
import org.dromara.scj.exam.domain.ScjExamSeat;
import org.dromara.scj.exam.domain.ScjExamSession;
import org.dromara.scj.exam.mapper.ScjExamIncidentMapper;
import org.dromara.scj.exam.mapper.ScjExamInvigilatorMapper;
import org.dromara.scj.exam.mapper.ScjExamRoomMapper;
import org.dromara.scj.exam.mapper.ScjExamSeatMapper;
import org.dromara.scj.exam.mapper.ScjExamSessionMapper;
import org.dromara.scj.exam.service.ExamService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("dev")
@DisplayName("重新分座：已存在的座位就地更新，不再逻辑删除后重复插入")
public class ExamSeatReassignTest {

    private final ScjExamRoomMapper roomMapper = mock(ScjExamRoomMapper.class);
    private final ScjExamSessionMapper sessionMapper = mock(ScjExamSessionMapper.class);
    private final ScjExamSeatMapper seatMapper = mock(ScjExamSeatMapper.class);
    private final ScjClassMemberMapper classMemberMapper = mock(ScjClassMemberMapper.class);
    private final ExamService service = new ExamService(
        roomMapper, sessionMapper, seatMapper, mock(ScjExamInvigilatorMapper.class),
        mock(ScjExamIncidentMapper.class), classMemberMapper);

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ScjExamSeat.class);
        TableInfoHelper.initTableInfo(assistant, ScjClassMember.class);
        TableInfoHelper.initTableInfo(assistant, ScjExamSession.class);
        TableInfoHelper.initTableInfo(assistant, ScjExamIncident.class);
    }

    @Test
    @DisplayName("重复分座保留原考生座位行并保留签到状态")
    public void reassignUpdatesInPlace() {
        when(classMemberMapper.selectList(any())).thenReturn(List.of(member(1L), member(2L)));
        ScjExamSeat existing = seat(11L, 1L, "A01", "checked_in");
        when(seatMapper.selectList(any())).thenReturn(List.of(existing));

        assertEquals(2, service.assignSeats(session()));

        ArgumentCaptor<ScjExamSeat> updated = ArgumentCaptor.forClass(ScjExamSeat.class);
        verify(seatMapper, org.mockito.Mockito.atLeastOnce()).updateById(updated.capture());
        ScjExamSeat last = updated.getAllValues().get(updated.getAllValues().size() - 1);
        assertEquals(11L, last.getId());
        assertEquals("A01", last.getSeatNo());
        assertEquals("checked_in", last.getStatus());
        verify(seatMapper, never()).deleteByIdPhysical(1L);
        verify(seatMapper).insert(any(ScjExamSeat.class));
    }

    @Test
    @DisplayName("退出班级的考生座位被移除，其余人不受影响")
    public void removedStudentSeatDeleted() {
        when(classMemberMapper.selectList(any())).thenReturn(List.of(member(1L)));
        ScjExamSeat keep = seat(11L, 1L, "A01", "assigned");
        ScjExamSeat gone = seat(13L, 3L, "A03", "assigned");
        when(seatMapper.selectList(any())).thenReturn(List.of(keep, gone));

        assertEquals(1, service.assignSeats(session()));

        verify(seatMapper, org.mockito.Mockito.atLeastOnce()).updateById(any(ScjExamSeat.class));
        verify(seatMapper).deleteByIdPhysical(13L);
        verify(seatMapper, never()).deleteByIdPhysical(11L);
    }

    private ScjExamSession session() {
        ScjExamSession session = new ScjExamSession();
        session.setId(45L);
        session.setClassId(83L);
        session.setCapacity(10);
        session.setStartAt(new Date());
        return session;
    }

    private ScjClassMember member(Long userId) {
        ScjClassMember member = new ScjClassMember();
        member.setClassId(83L);
        member.setUserId(userId);
        member.setMemberRole("student");
        return member;
    }

    private ScjExamSeat seat(Long id, Long userId, String seatNo, String status) {
        ScjExamSeat seat = new ScjExamSeat();
        seat.setId(id);
        seat.setSessionId(45L);
        seat.setUserId(userId);
        seat.setSeatNo(seatNo);
        seat.setTicketNo("20261029-45-" + seatNo.substring(1));
        seat.setStatus(status);
        return seat;
    }
}
