# 聚·济开发与交接指南

本仓库是同济大学校园信息聚合应用 TJ Information Aggregation。面向使用者的功能介绍见 [README](README.md)。修改功能时检查相关文档和现有测试，按实际行为更新说明。开发记录、调试步骤和验收数据写在这里或对应的 docs 文档。

## 项目与构建

- 当前基线为 alpha-0.4.3，versionCode 28。版本以 [app/build.gradle.kts](app/build.gradle.kts) 为准。预览版使用 alpha-主版本.次版本.修订号，每次分发递增 versionCode。
- 使用 Kotlin、Jetpack Compose、Miuix 0.8.8、Room 和应用内 WebView。Android Studio 打开仓库根目录，使用 JDK 25、Android SDK 37 和项目自带的 Gradle Wrapper。最低系统版本为 Android 10。
- 应用包名为 com.toddvibeslop.tjinformationaggregation。入口为 [MainActivity.kt](app/src/main/java/com/toddvibeslop/tjinformationaggregation/MainActivity.kt)。同目录下的 school 负责教务导入，notices 负责通知、订阅与提醒，CampusDirectory.kt 和 CampusFavorites.kt 负责校园入口。
- 应用图标采用原创矢量绘制，轮廓参考[同济大学四平路校区正门](https://caup.tongji.edu.cn/cgdjw/12/63/c19808a266851/page.htm)。

公开版采用独立发布签名。发布时构建 :app:assembleRelease，使用本机保存的聚·济发布密钥签名，校验包名、版本、签名和 SHA-256。证书 SHA-256 为 4906a73275d278221ff26b627d1cf430469820ce70f8a17198b4eebeab490299。密钥和口令保留在仓库外。项目原创代码采用 Apache License 2.0，发布依赖的声明见 THIRD_PARTY_NOTICES.md。

Windows 下使用 PowerShell 运行以下命令。调试包用于开发验证，路径为 app/build/outputs/apk/debug/app-debug.apk。

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebugAndroidTest
```

连接设备后先用 adb devices 确认目标。覆盖安装用 adb install -r，保留已有课表、登录状态和本地标记。若离线环境缺少 Gradle 设备测试依赖，可单独安装测试包并运行 AndroidJUnitRunner。

```powershell
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w com.toddvibeslop.tjinformationaggregation.test/androidx.test.runner.AndroidJUnitRunner
```

## 维护要点

### 课表与学校网页

- 课表和带日期的考试通过应用内学校网页只读导入。未导入时显示空状态。冷启动先等本地快照加载完成，再判断是否为空。学校信息管理支持撤销至上一版。
- 课表横滑切周，回本周按钮复位。总览显示整学期的上课周次。日视图只改变课程布局，考试周显示实际起止时间。
- 校历导入目前核对过同济大学 2026—2027 学年第一学期原版 PDF。扩展学期时同步核对校历、周次和节次。
- 官方入口复用 WebView 会话。保留已确认的同济 HTTP 回跳升级规则和提取白名单。切换网页账户需确认，清除共享会话会影响其他校内网页。外部社区和自定义网址使用系统浏览器。

### 通知与提醒

- 四栏顺序固定为 Canvas、学习通、知到、教务公告。教务公告仅从 1 系统工作台进入通知公告列表。打开应用时静默刷新，自动刷新间隔至少 30 分钟。网页可能恢复到上次打开的考试页，先回工作台。用标题和发布日期生成本地标识，保留置顶和最近 30 天的条目。原文由用户主动打开。
- Canvas 支持 RSS、iCal 和个人访问令牌。订阅支持手动刷新和每 6 小时的系统任务。检查订阅时先预览课程变动，确认后同步。单课失败应保留已有数据。日历只给日期时保留同日已知的精确时间。新精确时间优先，改期后重排提醒。仅日期的作业不安排小时级提醒。
- 令牌用 Android Keystore 管理的 AES-GCM 密钥加密，保存在私有 noBackupFilesDir。只在用户主动添加令牌时尝试从剪贴板填入，需手动验证。当前没有自动续期。遇到 401 时先复核身份。同账号更换令牌保留已读、收藏和本地完成状态。
- 学习通和知到只读取用户开启的应用实际推送的消息。系统通知访问权限与发送通知权限分别处理。用户未授权时仍可查看缓存。提醒由用户主动开启，默认提前 24 小时和 2 小时提醒作业截止，夜间免打扰为 23:00 至次日 08:00。
- Room 数据按来源、账户和远端编号定位。迁移需保留现有数据。作业完成和公告已读是独立状态。历史通知默认折叠。禁止将学号、令牌、订阅地址、Cookie、真实网页转储或私人调试记录写入仓库或日志。

### 界面

沿用 Miuix、现有标题避让、底栏动画和二级页过渡。通知来源切换使用无模糊滑块。教务公告状态卡与 Canvas 一致，顶部标签不加未读点。常用入口管理放在「其他」页右上角菜单。令牌输入页保持固定布局，键盘弹出时暂停底层毛玻璃采样。

## 验收与交接

当前基线通过 77 项单元测试和 4 项 Android 设备测试。实机确认统一认证、课表导入、1 系统公告同步、缓存恢复、已读和收藏、常用入口持久化。此次设备上 Canvas 公告订阅覆盖 8/11 门课，1 系统同步 14 条公告，其中 5 条置顶。数量仅代表测试时的数据。

真机已验证测试提醒送达，点击系统通知进入 Canvas 作业页。第三方真实推送及原通知跳转、锁屏自然定时任务和跨账户切换仍待验证。

- [通知与常用入口实施单](docs/notification-iteration.md) · [通知同步与真机记录](docs/notification-sync.md)
- [学校登录和课表导入](docs/school-import.md) · [教务网页配置](docs/school-profile.md)
- [Canvas 接入报告](docs/canvas-integration-report.md) · [2026-12-24 迭代报告](docs/iteration-2026-12-24-report.md)
- [项目实施方案](docs/plan.md) · [界面与动效规范](docs/design.md)
