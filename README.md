# 聚·济 · TJ Information Aggregation

面向日常校园生活的 Android 信息聚合应用。当前版本 **alpha-0.3.8**（versionCode 23）提供周课表、课程详情，以及同济大学教务网页的课表和有日期考试只读导入。未导入课程或考试时显示空状态；从“导入课程”或“导入考试”进入应用内学校网页，完成统一登录并等待页面就绪后点原生导入按钮。可在「我的 → 学校信息管理」查看导入状态或撤销到上一版。Android 真机已验证统一认证和真实课表导入。

有日期的考试按周显示，考试周只显示考试的实际起止时间。「我的 → 学校信息管理 → 账户管理」中的切换网页账户需要确认。「更多」包含课程导入、考试导入和课程设置。显示选项可打开学期总览，或在周视图和日视图之间切换。课表内横滑切周，离开本周后点“回本周”复位。点课程查看详情。「课程设置 → 校历导入」支持已核对的同济大学 2026—2027 学年第一学期原版 PDF，导入后启用真实学期周次。

「通知」当前接入同济 Canvas 个人访问令牌。通知页已重做：作业在前、公告在后；公告按学科卡片组织且只显示未读，已读公告收进底部折叠区且不计数；未完成作业统一按截止时间排序，无截止时间的放在末尾，可在详情页手动标记完成或撤销，状态只保存在本机，已完成或超时未交的作业进入「历史作业」，绿点表示已完成、红点表示超时未交。令牌管理已移到「我的 → 学校信息管理 → Canvas 通知与令牌」：可跳转 Canvas 添加令牌、从 Canvas 设置返回时尝试从剪贴板填入（仅填入、不自动保存）、手动「验证并同步」和移除令牌。公告支持本地缓存、详情、原文入口和已读状态；作业支持截止时间、开放/锁定时间、分值、提交状态、说明和原文入口。令牌用 Android Keystore 管理的 AES-GCM 密钥加密后只保存在应用私有 `noBackupFilesDir`，不会写入代码、日志或备份。当前未接入后台刷新、系统推送提醒、教务公开公告、学习通/知到通知监听或其他来源。

Canvas 公告与作业已在 Android 模拟器验证令牌保存、Room 迁移、同步、详情、已读、重启恢复和再次同步。alpha-0.3.3 已在真机验证手动同步、应用进程重启后缓存保留及再次同步。

- [学校登录与课表导入开发交接](docs/school-import.md)
- [通知聚合实施交接](docs/notification-sync.md)
- [Canvas 通知与作业截止时间接入汇报（2026-12-23）](docs/canvas-integration-report.md)
- [2026-12-24 迭代成果汇报](docs/iteration-2026-12-24-report.md)
- [同济大学教务网页配置](docs/school-profile.md)
- [实施方案与验收条件](docs/plan.md)
- [界面与动效规范](docs/design.md)

应用图标以[同济大学四平路校区正门](https://caup.tongji.edu.cn/cgdjw/12/63/c19808a266851/page.htm)为轮廓参考，使用原创矢量绘制。

## 当前限制

- 没有自动令牌续期：Canvas 个人访问令牌没有官方续期/到期查询接口，未实现自动 12/24 小时获取或续期；当前仅自动从剪贴板填入令牌输入框，需人工点「验证并同步」。遇到 Canvas 401 时通过本人身份接口复核。确认同一账号后，更新令牌保留已读公告和手动完成记录。自动续期需要学校批准的 OAuth 应用注册和刷新令牌，详见[通知接入说明](docs/notification-sync.md)。
- 令牌输入页使用固定布局。键盘弹出时保持输入框位置，底层页面暂停毛玻璃采样。真机测试记录见迭代汇报。

## 本地运行

用 Android Studio 打开根目录，使用 JDK 25、Android SDK 37 和项目自带的 Gradle Wrapper。Windows 下运行 `.\gradlew.bat :app:assembleDebug`，产物为 app/build/outputs/apk/debug/app-debug.apk。支持 Android 10 及以上。调试包仅供开发验证。

界面入口在 [MainActivity.kt](app/src/main/java/com/toddvibeslop/tjinformationaggregation/MainActivity.kt)。使用 Kotlin、Jetpack Compose 和 Miuix 0.8.8。预览阶段版本名统一采用 alpha-主版本.次版本.修订号，每次分发递增 versionCode。
