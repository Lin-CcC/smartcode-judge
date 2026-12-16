# deploy/compose — 本地与试点编排

> 状态：**未实现**（M0 设计基线）

## 目标服务

| 服务 | 端口 | 说明 |
|---|---|---|
| `nginx` | 80/443 | 反向代理、静态资源 |
| `web` | — | 构建后的 SPA（可由 nginx 直接托管） |
| `api` | 8080 | Spring Boot |
| `mysql` | 3306 | 仅内网 |
| `redis` | 6379 | 仅内网 |
| `minio` | 9000/9001 | 对象存储 |
| `judge` | — | 评测 Worker（开发用 Docker 执行器） |
| `llm-grader` | 8090 | 可选 |

## 网络

```text
edge: nginx
app:  web, api
data: mysql, redis, minio
judge: judge（禁止出站）
```

## 目标命令

```bash
cp .env.example .env
docker compose up -d
docker compose ps
docker compose logs -f api
```

## 约束

- 所有密码通过 `.env` 注入，禁止提交真实值。
- MySQL/Redis/MinIO 不暴露公网端口。
- 评测节点使用独立 compose 文件或独立主机。

## 关联

- [项目目录结构](../../docs/02-设计/项目目录结构.md) 第 7 节
- [里程碑](../../docs/03-计划/里程碑与实施路线.md) 第 8 节（环境缺口）
