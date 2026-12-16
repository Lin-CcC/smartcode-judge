package org.dromara.scj.exam.job;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.scj.activity.service.ActivityService;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 考试计时：到点自动交卷。
 *
 * <p>多实例部署时用 Redis 抢占锁，保证同一时刻只有一个节点执行；
 * 任务本身按 {@code status='in_progress' AND deadline_at < now} 取数，重复执行不会二次计分。
 */
@Slf4j
@EnableScheduling
@RequiredArgsConstructor
@Component
public class ExamTimingTask {

    private static final String LOCK_KEY = "scj:job:auto-submit";
    private static final String REQUEUE_LOCK_KEY = "scj:job:requeue-judge";
    private static final String CLIENT_OFFLINE_LOCK_KEY = "scj:job:client-offline";

    private final ActivityService activityService;
    private final org.dromara.scj.submission.service.SubmissionService submissionService;
    private final org.dromara.scj.proctor.service.ExamClientService examClientService;

    @Scheduled(fixedDelayString = "${scj.exam.auto-submit-interval-ms:30000}")
    public void autoSubmitOverdue() {
        if (!RedisUtils.setObjectIfAbsent(LOCK_KEY, "1", Duration.ofSeconds(25))) {
            return;
        }
        try {
            int count = activityService.autoSubmitOverdue();
            if (count > 0) {
                log.info("超时自动交卷完成 {} 份", count);
            }
        } catch (Exception e) {
            log.error("超时自动交卷任务失败", e);
        }
    }

    /**
     * 客户端离线扫描：授权后 60 秒无心跳记一条事件，恢复心跳时自动关闭。
     */
    @Scheduled(fixedDelayString = "${scj.exam.client-offline-interval-ms:30000}")
    public void scanClientOffline() {
        if (!RedisUtils.setObjectIfAbsent(CLIENT_OFFLINE_LOCK_KEY, "1", Duration.ofSeconds(25))) {
            return;
        }
        try {
            int count = examClientService.markOfflineSessions();
            if (count > 0) {
                log.warn("考试客户端离线 {} 个", count);
            }
        } catch (Exception e) {
            log.error("考试客户端离线扫描失败", e);
        }
    }

    /**
     * 评测补偿：把超过 2 分钟仍未出结果的提交重新入队。
     */
    @Scheduled(fixedDelayString = "${scj.judge.requeue-interval-ms:60000}")
    public void requeueStaleJudging() {
        if (!RedisUtils.setObjectIfAbsent(REQUEUE_LOCK_KEY, "1", Duration.ofSeconds(50))) {
            return;
        }
        try {
            int count = submissionService.requeueStale(120);
            if (count > 0) {
                log.warn("评测任务丢失，已补偿重投 {} 份", count);
            }
        } catch (Exception e) {
            log.error("评测补偿任务失败", e);
        }
    }
}
