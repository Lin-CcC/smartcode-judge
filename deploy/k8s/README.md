# deploy/k8s — 生产编排（P1）

> 状态：**规划中**，MVP 不使用

## 何时启用

满足任一条件再评估：

- 单机 Compose 无法承载压测目标（> 20 提交/秒持续）。
- 需要多副本零停机发布。
- 需要独立扩容评测节点池。

## 目标结构

```text
k8s/
├─ base/            Deployment / Service / Ingress / ConfigMap / HPA
└─ overlays/
   ├─ pilot/        单校试点（小规格）
   └─ prod/         生产（多副本、PDB、NetworkPolicy）
```

## 关键策略

- `NetworkPolicy`：数据层只允许 api 访问；judge 禁止出站。
- 评测节点用独立 NodePool（污点/容忍），避免与 Web 混部。
- Secret 由外部密钥管理注入，不落 Git。
- 数据库/对象存储优先使用外部托管或独立集群。

## 关联

- [ADR-001](../../docs/00-知识库/05-技术选型与ADR.md)
- [里程碑](../../docs/03-计划/里程碑与实施路线.md)
