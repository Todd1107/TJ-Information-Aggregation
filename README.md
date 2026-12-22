# TJ Information Aggregation

面向日常校园生活的 Android 信息聚合应用。当前版本 **alpha-0.1.3** 提供模拟周课表和课程详情。默认进入课表，可点按或拖动底栏切换页面。课表内横滑切周，离开本周后点“回本周”复位。点课程查看详情。课表右上角的导入图标可展开课程和考试两个占位选项。课表的更多菜单提供课程设置占位项，我的页面提供账户登录占位项。演示学期共 16 周，启动时所在周记为第 8 周。课程、教师、教室、周次和作息均为示例。未接入账号、网络、真实课程数据、系统通知或后台任务。

- [学校登录与课表导入开发交接](docs/school-import.md)
- [实施方案与验收条件](docs/plan.md)
- [界面与动效规范](docs/design.md)

## 本地运行

用 Android Studio 打开根目录，使用 JDK 25、Android SDK 37 和项目自带的 Gradle Wrapper。Windows 下运行 `.\gradlew.bat :app:assembleDebug`，产物为 app/build/outputs/apk/debug/app-debug.apk。支持 Android 10 及以上。调试包仅供开发验证。

界面入口在 [MainActivity.kt](app/src/main/java/com/toddvibeslop/tjinformationaggregation/MainActivity.kt)。使用 Kotlin、Jetpack Compose 和 Miuix 0.8.8。预览阶段版本名统一采用 alpha-主版本.次版本.修订号，每次分发递增 versionCode。
