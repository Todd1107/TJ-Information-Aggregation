# Canvas 通知与作业截止时间接入汇报

- **汇报时间：2026-12-23 08:38（Asia/Shanghai，UTC+8）**
- **应用版本：alpha-0.3.3（versionCode 18）**
- **覆盖阶段：** 2026-12-22 完成 Canvas 公告通知接入；2026-12-23 完成 Canvas 作业与截止时间接入、真实验证和回归。
- **当前结论：** 已用用户自备的 Canvas 个人访问令牌实现公告、作业和截止时间的只读同步、本地缓存、详情与原文入口；当前提供应用内截止时间视图和相对倒计时，尚未实现后台推送或系统通知提醒。

## 1. 交付摘要

| 能力 | 状态 | 说明 |
| --- | --- | --- |
| Canvas 个人令牌连接 | 已完成 | 通知页粘贴；Android Keystore AES-GCM 加密保存；不写代码、日志、备份 |
| 课程列表 | 已完成 | 官方 `GET /api/v1/courses`，学生 active，当前 11 门 |
| 公告 | 已完成 | 列表、详情、原文、本地已读、已读保留；当前 20 条 |
| 作业与截止时间 | 已完成 | 名称、课程、说明、`due_at`、`lock_at`、`unlock_at`、分值、提交类型、提交状态、原文；当前 28 项 |
| 截止时间视图 | 已完成 | 通知页“公告 / 作业”切换；“即将截止 / 已截止 / 未设截止时间”分组；相对倒计时 |
| 手动同步 | 已完成 | 公告增量回看；作业全量分页；重复同步不重复插入 |
| Room 迁移 | 已完成 | `notices.db` v1→v2，新增 `assignments` 表，旧公告与令牌保留 |
| 后台刷新 / 系统推送提醒 | 未实现 | 没有 WorkManager 定期任务、系统通知权限或后台提醒；当前为应用内查看 |
| 其他通知来源 | 未实现 | 教务公开公告、学习通、知到、其他 App 通知监听均未接入 |

## 2. 官方接口与数据口径

依据 Instructure 官方文档：

- [Canvas LMS API 总览](https://developerdocs.instructure.com/services/canvas.md)
- [Courses API](https://developerdocs.instructure.com/services/canvas/resources/courses.md)
- [Announcements API](https://developerdocs.instructure.com/services/canvas/resources/announcements.md)
- [Assignments API](https://developerdocs.instructure.com/services/canvas/resources/assignments.md)
- [分页规则（Link header）](https://developerdocs.instructure.com/services/canvas/basics/file.pagination.md)
- [限流与节流](https://developerdocs.instructure.com/services/canvas/basics/file.throttling.md)
- [Canvas API Policy](https://www.instructure.com/policies/canvas-api-policy)

实际只读请求：

| 用途 | 请求 | 实际结果（2026-12-23） |
| --- | --- | --- |
| 课程 | `GET /api/v1/courses?enrollment_type=student&enrollment_state=active&per_page=100` | HTTP 200，11 门，单页 |
| 公告 | `GET /api/v1/announcements`，11 个 `context_codes[]`，本学期时间窗，`active_only=true`，`per_page=50` | HTTP 200，20 条，单页 |
| 作业 | `GET /api/v1/courses/:course_id/assignments?per_page=50&order_by=due_at&order=asc&published=true&include[]=submission` | 11 门课程逐门分页，HTTP 200，共 28 项，均为单页 |

时间口径：

- Canvas 返回的 `due_at`、`lock_at`、`unlock_at` 为 UTC ISO 8601（本次实际均为 `Z` 结尾）。
- 本地存储为 UTC 毫秒时间戳，界面按设备时区显示；本次模拟器为 `Asia/Shanghai`，例如 `2026-12-29T15:59:00Z` 显示为 `12-29 23:59`。
- 以 `due_at` 作为“截止时间”主字段；`lock_at` 作为锁定时间单独展示。没有 `due_at` 的作业不丢弃，归入“未设截止时间”，若有 `lock_at` 则显示锁定时间。
- 作业统计：28 项中 25 项有 `due_at`，3 项没有 `due_at`；在 2026-12-23 08:27 请求时刻，5 项在将来截止，20 项已过 `due_at`。
- 没有 `due_at` 且没有 `lock_at` 的作业 1 项；另 2 项没有 `due_at` 但有 `lock_at`。

## 3. 公告接入（第一阶段，2026-12-22）

- 用户自备个人访问令牌，通知页粘贴后手动同步；不采用 OAuth，不内置任何令牌。
- 公告拉取：`context_codes[]` 批量请求，`start_date`/`end_date` 本学期范围，`active_only=true`，每页 50，跟随 `Link` 的 `next`。
- 同步窗口：首次向前回看 120 天；后续从上次成功时间向前重叠 48 小时；课程列表缓存 24 小时。
- 本地缓存：Room `notices.db`；保留本地已读和 `firstSeenAt`；正文从 HTML 清理为纯文本；原文链接仅允许 `https://canvas.tongji.edu.cn/courses/...`。
- 兼容 `posted_at=null`（回退 `created_at`）和作者字段为空。
- 详情打开即标为已读，可切换已读/未读；支持“全部已读”；强停重启后保持连接和已读状态。
- 错误处理：401 进入“需要重新输入访问令牌”；429 读取 `Retry-After`；5xx/网络错误指数退避；403、格式错误、重复游标、非法下一页等保留旧缓存、不推进成功游标。
- 首次实测（2026-12-22）：11 门课程、20 条公告；模拟器验证无效令牌不保存、真实令牌保存、列表/详情、自动已读、重启恢复、再次同步。

## 4. 作业与截止时间接入（第二阶段，2026-12-23）

### 4.1 读取字段

从 Assignments API 读取并保存：

- 作业：`id`、`name`、`description`、`due_at`、`lock_at`、`unlock_at`、`html_url`、`points_possible`、`submission_types`、`published`、`omit_from_final_grade`。
- 当前用户的提交摘要：`submission.submitted_at`、`submission.workflow_state`、`submission.excused`。

**不保存**分数、等级、评语、答案、提交正文、Rubric 或附件。虽然请求了 `include[]=submission`，生产 DTO 只解析上述三个提交字段，Room `assignments` 表也没有 score/grade 列。

### 4.2 同步与合并

- 每次手动同步对每门在修课程串行请求作业，`published=true`，按 `due_at` 升序；跟随 `Link` 的 `next`，限制页数和总条数；拒绝非 Canvas API 白名单或带 `access_token` 的下一页链接。
- 作业不设时间窗口，每次读取全部已发布分页；当前 11 门课程共 28 项。
- 公告和作业都成功后才在同一个 Room 事务中写入；任一步失败则不写入半成品、保留旧缓存。
- 作业按 `remoteId = courseId:assignmentId` 去重；合并时保留首次出现时间，内容变化时按内容哈希更新。
- 第二次手动同步实测：公告 0 条（新增 0），作业 28 项（新增 0），总作业数保持 28。

### 4.3 本地存储与迁移

- `notices.db` 从 v1 升级到 v2，新增 `assignments` 表（复合主键 `sourceId + accountKey + remoteId`）。
- 迁移只新增表，不重建公告、课程、同步状态或凭据文件。
- 模拟器实测：覆盖安装 alpha-0.3.3 后，升级前已有 20 条公告、19 条未读和加密令牌均保留；随后同步填入 28 项作业。
- 删除/替换令牌时同时清理该本地分区的公告、作业、课程缓存和同步状态。

### 4.4 通知页交互

- 连接后显示“公告 20 / 作业 28”两个切换入口；顶部摘要显示“11 门在修课程 · 20 条公告 · 28 项作业”和“0 条公告未读 · 5 项作业即将截止”。
- 作业页按三组展示：
  1. **即将截止**：`due_at >= 当前时间`，按截止时间升序；标题加粗，显示 `MM-dd HH:mm 截止 · N 天后截止 / 明天截止 / N 小时后截止 / N 分钟后截止`。
  2. **已截止**：`due_at < 当前时间`，按截止时间倒序；显示“已截止”。
  3. **未设截止时间**：没有 `due_at`；如有 `lock_at`，显示“锁定 MM-dd HH:mm”。
- 作业行显示课程、分值、提交状态（已提交 / 未提交 / 已免交，仅在能由接口字段确认时显示）和截止时间。
- 作业详情显示标题、课程、截止与相对倒计时、开放时间、锁定时间、分值、提交状态、是否计入总评、提交类型、说明全文和“打开原文”。
- 作业原文入口仅允许 `https://canvas.tongji.edu.cn/courses/.../assignments/...`，通过系统浏览器打开；模拟器上已确认会启动 Chrome。
- 无作业时显示空状态并提示手动同步；公告页原有已读/详情/原文行为保持不变。

### 4.5 关于“提醒”

本轮实现的是**应用内截止时间提醒视图**：作业按紧急程度分组，显示即将截止数量和相对倒计时，并突出即将截止项。它**不会**在应用未打开时发出系统通知，也不会在后台定时刷新。真正的前台/后台系统提醒（通知权限、WorkManager 定期同步、通知渠道、开机重排）尚未实现，应在下一阶段单独设计和验证。

## 5. 安全、隐私与账户状态

- 令牌用 Android Keystore 中不可导出的 AES 密钥加密，AES/GCM/NoPadding；每次保存由 Keystore 生成新的随机 IV；密文写入应用私有 `noBackupFilesDir/canvas_credential.v1`。
- 当前凭据文件 158 字节；检查确认不含明文令牌、`Bearer` 或可读 JSON；logcat 中未出现令牌或 `Bearer`。
- 仓库、文档、测试、APK 中均不含真实令牌、真实公告/作业内容或成绩数据；测试使用合成数据，真实响应临时文件仅用于烟测并已删除。
- 请求仅使用 HTTPS `canvas.tongji.edu.cn`，只允许 `/api/v1/...`，不自动跟随重定向，拒绝非白名单的下一页链接。
- 本轮使用用户个人令牌，未核实学校对第三方应用接入的审批；这是独立集成，不代表学校或 Canvas 官方批准。官方 API Policy 要求使用方式符合学校规则。
- **令牌失效事件与验证：** 2026-12-22 23:35 之后，Canvas 对旧令牌返回 HTTP 401 `Invalid access token.`；当时 Canvas 令牌详情显示“过期：从不”。HTTP 401 只确认服务端拒绝了旧令牌，具体失效原因尚未核实。应用正确进入“需要重新输入访问令牌”并保留旧缓存。2026-12-23 08:26 用户重新生成并覆盖令牌文件后，课程接口恢复 200，重新保存后同步恢复。
- **账户分区行为：** 同一令牌重新保存沿用分区；更换为不同令牌会验证后建立新分区并清理旧 Canvas 数据。本次因重新生成令牌，旧公告已读状态被重置，重新同步后为 20 条公告、28 项作业。该行为已在界面提示和文档中说明。

## 6. 验证结果（2026-12-23 08:38）

| 项目 | 结果 |
| --- | --- |
| JVM 单元测试 | **55 个测试，0 失败**；含作业解析/分页/合并/倒计时 5 个新测试，以及使用新令牌的真实 API 烟测（课程、公告、作业） |
| 构建 | `:app:assembleDebug` 成功；APK 为 **alpha-0.3.3（versionCode 18）** |
| Android lint | **0 errors，33 warnings**（既有依赖/模板类警告，无新增通知错误） |
| 真实 API 作业 | 11 门课程，28 项作业；25 项有截止时间，3 项未设；请求时刻 5 项即将截止 |
| 真实 API 公告 | 20 条；生产客户端解析通过；`posted_at` 为空和作者为空的情况通过 |
| Room 迁移 | 覆盖安装后 `PRAGMA user_version = 2`；升级时保留 20 条公告、19 条未读和加密令牌 |
| 模拟器同步 | 重新保存令牌后“同步完成：公告 20 条（新增 20 条），作业 28 项（新增 28 项）” |
| 模拟器作业界面 | “即将截止 5 项”、已截止、未设截止时间分组；详情显示截止/开放/锁定/分值/提交状态/说明/原文 |
| 模拟器再次同步 | 公告 0 条（新增 0），作业 28 项（新增 0）；总数保持 28 |
| 数据库审计 | `assignments` 28 行（25 行有 `dueAtEpochMs`，3 行为空）；无 score/grade 列；公告 20 行 |
| 凭据审计 | 158 字节密文；明文令牌/`Bearer` 检查均为 false；设备日志无令牌 |
| 原文入口 | 模拟器点击“打开原文”启动系统 Chrome，返回后回到作业详情 |
| 后续真机复测 | 见下节 |

### 真机复测（2026-12-23）

alpha-0.3.3 覆盖安装到 Android 真机后，由用户在手机上输入个人令牌并完成手动同步。验证时显示 11 门在修课程、20 条公告和 28 项作业。强停应用并重新启动，确认进程已重建。在发起同步前，本地公告数、作业数、未读数及 Canvas 连接状态均保持一致。作业页可打开并显示截止时间分组。随后手动同步成功，公告和作业均无新增，缓存数量保持不变。

## 7. 关键改动文件

- [CanvasModels.kt](../app/src/main/java/com/toddvibeslop/tjinformationaggregation/notices/CanvasModels.kt)：公告/作业模型、同步结果字段。
- [CanvasApiClient.kt](../app/src/main/java/com/toddvibeslop/tjinformationaggregation/notices/CanvasApiClient.kt)：课程、公告、作业 API、分页与字段映射。
- [AssignmentMerge.kt](../app/src/main/java/com/toddvibeslop/tjinformationaggregation/notices/AssignmentMerge.kt)：作业去重、更新与首次出现时间保留。
- [NoticesDatabase.kt](../app/src/main/java/com/toddvibeslop/tjinformationaggregation/notices/data/NoticesDatabase.kt)：Room v2、`assignments` 表、v1→v2 迁移。
- [CanvasNoticesRepository.kt](../app/src/main/java/com/toddvibeslop/tjinformationaggregation/notices/data/CanvasNoticesRepository.kt)：同步编排、事务写入、失败回退、清理分区。
- [NoticesViewModel.kt](../app/src/main/java/com/toddvibeslop/tjinformationaggregation/notices/NoticesViewModel.kt)：作业状态流与 UI 状态。
- [NoticesUi.kt](../app/src/main/java/com/toddvibeslop/tjinformationaggregation/notices/NoticesUi.kt)：公告/作业切换、截止分组、作业详情和倒计时。
- [MainActivity.kt](../app/src/main/java/com/toddvibeslop/tjinformationaggregation/MainActivity.kt)：通知页与作业详情浮层接线。
- [AssignmentTest.kt](../app/src/test/java/com/toddvibeslop/tjinformationaggregation/notices/AssignmentTest.kt)：作业 API/合并/标签测试。
- [CanvasLiveSmokeTest.kt](../app/src/test/java/com/toddvibeslop/tjinformationaggregation/notices/CanvasLiveSmokeTest.kt)：真实 API 可选烟测。
- [notification-sync.md](notification-sync.md)：当前实现状态与交接更新。
- [README.md](../README.md)：版本与功能说明。

## 8. 时间线

| 时间（Asia/Shanghai） | 事件 |
| --- | --- |
| 2026-12-22 22:45 | 开始使用用户个人令牌探测 Canvas 官方 API |
| 2026-12-22 23:24 | 公告通知版本 alpha-0.3.2 构建、模拟器验证完成 |
| 2026-12-22 23:35 后 | 旧令牌被 Canvas 判定无效；应用进入 401 重新输入状态 |
| 2026-12-23 08:25 | 复核 401，确认非过期；用户重新生成令牌 |
| 2026-12-23 08:26 | 新令牌生效，课程接口恢复 200 |
| 2026-12-23 08:27 | 模拟器更换令牌并同步：20 条公告、28 项作业；Room v2 迁移验证 |
| 2026-12-23 08:30 | 完成作业/截止时间界面验证与数据库、凭据审计 |
| 2026-12-23 08:38 | 55 个测试、构建、lint 完成；本汇报写入文档 |

## 9. 后续建议

1. 若需要真正的“截止前提醒”，下一阶段实现 WorkManager 定期同步 + Android 通知渠道 + POST_NOTIFICATIONS 权限 + 开机/升级重排，并对“已提交/已免交/已截止”决定是否抑制提醒。
2. 令牌重新生成后，可考虑通过 `GET /api/v1/users/self` 识别同一 Canvas 用户，保留其本地已读状态，而不是建立新分区；当前版本尚未实现。
3. 可考虑在作业列表加入“仅显示未提交”或“隐藏已提交”筛选，但需要谨慎处理 Canvas 对 `workflow_state` 的语义差异，避免把已提交作业误标为待办。
4. 继续遵守学校对第三方集成和 API 使用的规定；未经确认不扩大读取范围，不写回 Canvas 提交状态或成绩。
