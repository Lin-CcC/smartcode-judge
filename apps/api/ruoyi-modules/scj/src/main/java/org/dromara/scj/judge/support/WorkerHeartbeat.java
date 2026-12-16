package org.dromara.scj.judge.support;

/**
 * Worker 上报的心跳快照。{@code atMillis} 是 Worker 侧时间，判在线与否只看后端时钟差。
 */
public record WorkerHeartbeat(Long atMillis, Long pid, String host, String startedAt) {
}
