# apps/proctor-miniapp — 监考小程序

> 状态：**未实现**（M3 范围，DEC-12 待确认）  
> 技术：uni-app（Vue 3 + TypeScript）→ 微信小程序；可条件编译输出 H5

## 职责

- 监考员登录、查看本人监考场次。
- 场次签到、考生核验（扫码/学号）。
- 异常事件上报（类型/说明/涉及考生）。
- 不排考、不改分、不查看考生代码与答题内容。

## 目录（目标）

```text
apps/proctor-miniapp/
├─ package.json
├─ src/
│  ├─ pages/{login,sessions,session,verify,incident,me}/
│  ├─ api/proctor.ts
│  ├─ stores/session.ts
│  ├─ utils/request.ts
│  └─ manifest.json
└─ README.md
```

见 [项目目录结构](../../docs/02-设计/项目目录结构.md) 第 3.1 节。

## 约束

- 只调用 `/auth/login` 与 `/scj/proctor/**`；不新增小程序专用业务接口。
- 登录 `clientId=miniapp`；令牌与 Web 会话隔离，不拼进 URL。
- 不采集定位、通讯录、相册；拍照取证为 P2，需单独授权。
- `manifest.json` 不提交 AppSecret；密钥走部署环境变量。
- 必须配置 HTTPS 合法域名；开发期使用测试号。

## 关联文档

- [SRS](../../docs/01-需求/软件需求规格说明书.md) §4.12
- [SDD](../../docs/02-设计/软件详细设计说明书.md) §5.9、§10.1
- [API 规范](../../docs/02-设计/API接口规范.md) §6.7
- [决策清单](../../docs/03-计划/决策清单.md) DEC-04 / DEC-12
