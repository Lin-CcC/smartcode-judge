package org.dromara.scj.judge.support;

/** 一条队列的积压读数。{@code key} 是 Redis 列表键，{@code label} 是给管理端看的中文名。 */
public record QueueDepth(String key, String label, int depth) {
}
