package org.dromara.scj.activity.domain.vo;

import lombok.Data;
import org.dromara.scj.activity.domain.ScjActivity;
import org.dromara.scj.activity.service.ActivityPhase;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 学生端题目集列表行。
 *
 * <p>不再直接吐 {@code ScjActivity} 实体：实体带 ownerId/createDept/delFlag，学生不该看到这些。
 *
 * <p>换算与排序放在 VO 上的静态方法而不是服务里，是为了能穷举测试而不必伪造登录态——
 * 分区排错序（把"已结束"顶到最前）是学生最容易踩到的坑。
 */
@Data
public class MyActivityVo {

    private static final Map<String, Integer> PHASE_ORDER = Map.of("active", 0, "upcoming", 1, "closed", 2);

    private Long id;
    private String title;
    /** practice / homework / exam */
    private String kind;
    private Long courseId;
    private Long classId;
    private Date startAt;
    private Date endAt;
    private Integer durationMin;
    /** draft / published / closed */
    private String status;
    /** upcoming / active / closed，服务端算 */
    private String phase;
    private Integer problemCount;

    public static MyActivityVo of(ScjActivity activity, int problemCount, Date now) {
        MyActivityVo vo = new MyActivityVo();
        vo.setId(activity.getId());
        vo.setTitle(activity.getTitle());
        vo.setKind(activity.getKind());
        vo.setCourseId(activity.getCourseId());
        vo.setClassId(activity.getClassId());
        vo.setStartAt(activity.getStartAt());
        vo.setEndAt(activity.getEndAt());
        vo.setDurationMin(activity.getDurationMin());
        vo.setStatus(activity.getStatus());
        vo.setPhase(ActivityPhase.of(activity.getStartAt(), activity.getEndAt(), activity.getStatus(), now)
            .name().toLowerCase());
        vo.setProblemCount(problemCount);
        return vo;
    }

    /** 进行中优先、未开始次之、已结束沉底；同组内开始时间新的在前，无开始时间的排末。 */
    public static List<MyActivityVo> ordered(List<ScjActivity> rows, Map<Long, Integer> counts, Date now) {
        List<MyActivityVo> result = new ArrayList<>();
        for (ScjActivity activity : rows) {
            result.add(of(activity, counts.getOrDefault(activity.getId(), 0), now));
        }
        result.sort(Comparator.comparingInt((MyActivityVo vo) -> PHASE_ORDER.getOrDefault(vo.getPhase(), 3))
            .thenComparing(MyActivityVo::getStartAt, Comparator.nullsLast(Comparator.reverseOrder())));
        return result;
    }
}
