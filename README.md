# 聚·济

> **项目处于初步开发阶段。** 当前为 Alpha 预览版，学校网页变动可能影响导入与同步。

聚·济把同济大学的课表、考试、作业和校园消息放在一起，支持 Android 10 及以上的手机和平板。

[下载 alpha-0.10.2 安装包](https://github.com/Todd1107/TJ-Information-Aggregation/releases/download/alpha-0.10.2/JuJi-alpha-0.10.2.apk) · [更新记录](https://github.com/Todd1107/TJ-Information-Aggregation/releases)

## 日常使用

- **日程**　从教务系统导入课程和考试，按天、周或学期查看。查看课程关联的待办和考试，查空闲、调课或安排复习。长按可拖动个人日程，重复安排可单独修改，时间冲突仍能保存。
- **待办与通知**　同步 Canvas 作业和公告，单独展示 1 系统教务公告。可从手机通知中识别作业、会议和讲座，跟踪改期，手动合并或拆分待办，单独设置提醒。
- **全局搜索**　在「我的」查找课程、考试、个人日程、消息和校园入口。
- **校园入口**　收藏教务系统、邮箱和图书馆等常用网站，校内网页可复用统一认证。
- **桌面小组件**　查看下一项安排、今日安排、近期待办、一周日程或综合信息，分别设置配色、透明度和字号。

首次使用可从「日程 → 更多 → 导入」选择课程或考试，在「我的 → 学校信息管理」连接 Canvas。应用默认每天在前台检查一次 GitHub 更新，下载和安装由你确认。可在「我的 → 检查更新」关闭自动检查。

## 数据与隐私

课表、通知缓存和个人标记保存在本机。可从「我的 → 数据与提醒」导出加密备份或恢复数据。备份不含登录凭据、通知原文和开发者采集记录，密码遗失无法恢复。自动登录可选，凭据在本机加密保存。手动完成待办不会向 Canvas 提交作业。

学习通、知到、微信和 QQ 监听默认关闭。授权后只能读取系统通知中可见的内容，无法读取聊天记录。消息在本机筛选，重要时间请核对原文。开发者模式需单独开启，导出的原始通知为明文，请妥善保管。

## 开源与许可

感谢 [Miuix](https://github.com/compose-miuix-ui/miuix)、[AndroidX](https://github.com/androidx/androidx)、[Kotlin](https://github.com/JetBrains/kotlin)、[kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) 和 [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization)。

构建与测试使用 [Gradle](https://github.com/gradle/gradle)、[Foojay Toolchains](https://github.com/gradle/foojay-toolchains)、[KSP](https://github.com/google/ksp)、[JUnit 4](https://github.com/junit-team/junit4) 和 [AndroidX Test](https://github.com/android/android-test)。认证流程参考 [AppAuth Android](https://github.com/openid/AppAuth-Android)。

© 2026 Todd1107 · [Apache License 2.0](LICENSE) · [第三方声明](THIRD_PARTY_NOTICES.md)
