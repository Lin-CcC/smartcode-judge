# tests/e2e — 端到端测试

> 状态：**未实现**（M1 起逐步补充）

## 目标

- 覆盖验收场景 AC-01～AC-14。
- 每次发布前跑主链路；考试相关场景在预发环境跑。

## 结构

```text
specs/          Playwright 用例
fixtures/       用户、题目、提交样例
judge-cases/    沙箱恶意/边界用例
```

## 必测清单

| 用例 | 对应验收 |
|---|---|
| 建题→发布→答题→AC | AC-01 |
| 考试计时/到时拒绝提交 | AC-02 |
| 多次提交取最高分 | AC-03 |
| 死循环 TLE | AC-04 |
| 网络访问被拒 | AC-05 |
| fork 炸弹被限制 | AC-06 |
| 节点宕机任务接管 | AC-07 |
| 批量重判 | AC-08 |
| LLM 建议与人工拒绝 | AC-09 |
| 调分与成绩发布 | AC-10 |
| CSV 导出对账 | AC-11 |
| 断网恢复 | AC-12 |
| 越权访问 | AC-13 |
| 关闭 LLM 不影响主链路 | AC-14 |

## 命令（目标）

```bash
npx playwright test
npx playwright test specs/exam.spec.ts --headed
```
