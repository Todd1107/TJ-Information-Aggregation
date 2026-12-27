# 聚·济

> **项目处于初步开发阶段。** 目前提供 Alpha 预览版，功能和界面仍在调整。学校网页或课程平台更新后，导入和同步可能暂时失效。

**把同济的课表、作业和校园通知放在一起。**

聚·济是一款面向同济大学学生的 Android 应用。上课前查教室，课后看还有哪些作业要交，选课时翻出教务公告，都可以从这里开始。

[下载 alpha-0.4.5 安装包](https://github.com/Todd1107/TJ-Information-Aggregation/releases/download/alpha-0.4.5/JuJi-alpha-0.4.5.apk) · 支持 Android 10 及以上版本。

首次从本地调试版切换到公开版时，签名不同，需要先卸载调试版。卸载会清除本机课表、通知缓存、个人标记和登录状态。

## 在平板上使用

横屏宽窗口下，点按或拖动左侧导航即可上下切换页面。点开课程，右侧窄栏会显示详情，左侧仍能查看整周课表。直接点另一节课就能对照时间和教室，点 × 收起详情。通知列表和正文也能并排阅读，上滑时仍可切换消息源。

## 上课和考试

登录同济教学一体化系统，导入课表和考试安排。左右滑动查看不同周次，点开课程卡片就能看到上课时间、地点和教师。

- **日视图**适合查看当天的安排。
- **周视图**把一周的课程排在同一张表里。
- **学期总览**把整学期的课程放在一起，标出每门课的上课周次。

考试周按实际考试时间显示。导入校历后，课表会根据学期日期计算当前周次。

## 作业和通知

| 来源 | 在聚·济里能看到什么 |
| --- | --- |
| Canvas | 按截止时间排列的作业，以及按课程分组的公告 |
| 学习通、知到 | 授权后由这两个应用推送到手机的消息 |
| 教务公告 | 同济 1 系统最近 30 天的公告和置顶通知 |

忘了哪天交作业，可以在「通知」里查看截止时间。没有截止时间的作业支持在本机手动标记完成。新公告和作业截止提醒可在「我的 → 通知管理」开启。

左滑切换已读状态，长按可以多选、置顶或收藏。历史通知默认折叠，想找之前的消息时再展开。

## 常用入口

「其他」收录了教务系统、同济邮箱、图书馆和学生社区等入口。长按常用网站即可把它放到页面顶部。右上角的「更多」菜单支持添加自定义网址和拖动排序。

校内网页优先复用统一身份认证会话。可在「我的 → 学校信息管理 → 自动登录」选择保存账号和密码。聚·济使用 Android Keystore 加密保存在本机，登录时在同济统一认证页面填写。学校要求验证码时需手动完成。可随时在同一入口删除凭据，切换网页账户也会清除保存的账号和密码。

## 第一次使用

1. 在「课表」右上角打开「更多」，选择「导入课程」或「导入考试」。完成学校登录后，等网页加载完毕，点导入按钮。
2. 在「我的 → 学校信息管理 → Canvas 通知」检查课程和日历订阅，确认后同步。登录 Canvas 网页后可以同步作业提交状态和具体截止时间，无需个人访问令牌。
3. 在「通知 → 教务公告」点刷新。首次连接成功后，打开应用即可静默更新。
4. 如果需要收集学习通或知到的消息，在「我的 → 通知管理」开启对应的监听开关，并授予系统通知访问权限。

课表、通知缓存和个人标记保存在手机上。断网时仍可查看已导入的课表和已缓存的通知。

## 开源项目与致谢

聚·济使用了以下开源项目。感谢维护者和贡献者。

| 项目 | 在聚·济中的用途 |
| --- | --- |
| [Miuix](https://github.com/compose-miuix-ui/miuix) | 界面组件、主题和图标 |
| [AndroidX](https://github.com/androidx/androidx) | Jetpack Compose 界面、Material 图标、Activity、Lifecycle、ViewModel 和 Room 本地数据库 |
| [Kotlin](https://github.com/JetBrains/kotlin) | 应用开发语言及 Compose、序列化编译插件 |
| [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) | 异步同步任务和界面状态更新 |
| [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) | JSON 数据解析与保存 |

构建和测试使用 [Gradle](https://github.com/gradle/gradle)、[Foojay Toolchains](https://github.com/gradle/foojay-toolchains)、[KSP](https://github.com/google/ksp)、[JUnit 4](https://github.com/junit-team/junit4) 和 [AndroidX Test](https://github.com/android/android-test)。

学校登录的开发文档引用了 [AppAuth Android](https://github.com/openid/AppAuth-Android) 的认证流程说明。

## 许可证

聚·济原创代码版权所有 © 2026 Todd1107，采用 [Apache License 2.0](LICENSE)。第三方组件及相关声明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
