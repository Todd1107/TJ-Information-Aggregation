package com.toddvibeslop.tjinformationaggregation

import android.app.Activity
import android.app.ActivityManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.webkit.CookieManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.ReportDrawnWhen
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.async
import kotlinx.coroutines.Deferred
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.activity.compose.BackHandler
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import com.toddvibeslop.tjinformationaggregation.school.ImportState
import com.toddvibeslop.tjinformationaggregation.school.SchoolViewModel
import com.toddvibeslop.tjinformationaggregation.school.web.SchoolWebScreen
import com.toddvibeslop.tjinformationaggregation.school.web.WebPurpose
import com.toddvibeslop.tjinformationaggregation.notices.*
import com.toddvibeslop.tjinformationaggregation.notices.data.*
import androidx.compose.runtime.CompositionLocalProvider

import com.toddvibeslop.tjinformationaggregation.notices.AssignmentDetailPage
import com.toddvibeslop.tjinformationaggregation.notices.NoticesPage
import com.toddvibeslop.tjinformationaggregation.notices.DEVICE_SOURCE
import com.toddvibeslop.tjinformationaggregation.notices.DEVICE_ACCOUNT
import com.toddvibeslop.tjinformationaggregation.notices.data.NoticesDatabase
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.toddvibeslop.tjinformationaggregation.notices.NoticesUiState
import com.toddvibeslop.tjinformationaggregation.notices.NoticesViewModel
import com.toddvibeslop.tjinformationaggregation.notices.CanvasSettingsPage
import com.toddvibeslop.tjinformationaggregation.notices.CanvasSubscriptionsPage
import java.time.LocalDate
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

class MainActivity : ComponentActivity() {
    private var destination by mutableStateOf<android.content.Intent?>(null)
    // Only our immutable reminder PendingIntent can enter the private alias with row identifiers.
    private fun internalDestination(source: android.content.Intent): android.content.Intent? = when {
        source.component?.className == "$packageName.ReminderTarget" -> source
        source.action == "juji.bulletins" -> android.content.Intent("juji.bulletins").putExtra("channel", ONE_SOURCE_ID)
        source.action == "juji.tasks" -> android.content.Intent("juji.tasks").putExtra("channel", "deadline")
        source.action == "juji.schedule" -> android.content.Intent("juji.schedule")
        else -> null
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        destination = internalDestination(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshDeviceNotices(applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val schoolFactory = lifecycleScope.async(Dispatchers.IO) {
            SchoolViewModel.factory(applicationContext)
        }
        val appLabel = getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= 33) {
            setTaskDescription(
                ActivityManager.TaskDescription.Builder()
                    .setLabel(appLabel)
                    .setIcon(R.mipmap.juji_launcher)
                    .build(),
            )
        } else {
            @Suppress("DEPRECATION")
            setTaskDescription(ActivityManager.TaskDescription(appLabel, null as Bitmap?, 0))
        }
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(transparent, transparent),
            navigationBarStyle = SystemBarStyle.auto(transparent, transparent),
        )
        window.isNavigationBarContrastEnforced = false
        destination = internalDestination(intent)
        setContent { CampusApp(schoolFactory, destination) { destination = null } }
    }
}

internal enum class Section(val title: String, val icon: () -> ImageVector, val headline: String, val hint: String = "") {
    Schedule("日程", { Icons.Filled.CalendarMonth }, "还没有日程", "点右上角「更多」选择「导入」"),
    Notices("待办&通知", { Icons.Filled.Notifications }, "暂无通知", "连接 Canvas 后可手动同步课程公告"),
    More("其他", { Icons.Filled.GridView }, "暂无其他功能"),
    Profile("我的", { Icons.Filled.Person }, "学校网页导入"),
}

@Composable
private fun CampusApp(schoolFactory: Deferred<ViewModelProvider.Factory>, destination: android.content.Intent?, consume: () -> Unit) {
    val context = LocalContext.current
    val viewModelFactory by produceState<ViewModelProvider.Factory?>(null, schoolFactory) {
        value = schoolFactory.await()
    }
    val factory = viewModelFactory
    if (factory == null) {
        val dark = isSystemInDarkTheme()
        Box(Modifier.fillMaxSize().background(if (dark) Color.Black else Color(0xFFF3F3F3)))
        return
    }
    val viewModel: SchoolViewModel = viewModel(factory = factory)
    var noticesRequested by rememberSaveable { mutableStateOf(destination?.hasExtra("channel") == true) }
    LaunchedEffect(destination) { if (destination?.hasExtra("channel") == true) noticesRequested = true }
    val noticesViewModel = if (noticesRequested) {
        val noticesFactory = remember(context.applicationContext) { NoticesViewModel.factory(context.applicationContext) }
        viewModel<NoticesViewModel>(factory = noticesFactory)
    } else null
    val noticesState = noticesViewModel?.state?.collectAsState()?.value ?: NoticesUiState()
    LaunchedEffect(noticesViewModel) { noticesViewModel?.ensureInitialized() }
    val snapshots by viewModel.scheduleSnapshots.collectAsState()
    val term by viewModel.activeTerm.collectAsState()
    val timetable = snapshots?.timetable?.takeIf { it.term == term }
    val exams = snapshots?.exams?.takeIf { it.term == term }
    val importState by viewModel.importState.collectAsState()
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
        surfaceVariant = Color(0xFF323235),
        background = Color.Black,
        surface = Color.Black,
        surfaceContainer = Color(0xFF1C1C1E),
        secondaryContainer = Color(0xFFDEAE40),
        onSurfaceVariantSummary = Color(0xFFAEAEB4),
        tertiaryContainer = Color(0xFF30CB52),
    ) else lightColorScheme(
        surfaceVariant = Color(0xFFFAFAFA),
        background = Color(0xFFF3F3F3),
        surface = Color(0xFFF3F3F3),
        surfaceContainer = Color.White,
        secondaryContainer = Color(0xFFF7C959),
        onSurfaceVariantSummary = Color(0xFF6D6D73),
        tertiaryContainer = Color(0xFF30CB52),
    )
    MiuixTheme(colors = colors) {
        val darkTheme = isSystemInDarkTheme()
        val view = LocalView.current
        LaunchedEffect(view, darkTheme) {
            val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightNavigationBars = !darkTheme
                isAppearanceLightStatusBars = !darkTheme
            }
        }
        val today by produceState(LocalDate.now(campusZone)) {
            while (true) {
                value = LocalDate.now(campusZone)
                kotlinx.coroutines.delay(60_000)
            }
        }
        val owner = term.accountKey
        val store = remember(term) { planStore(context, owner, term.id) }
        var changes by remember(store) { mutableStateOf(store.changes()) }
        var edits by remember(store) { mutableStateOf(store.todoEdits()) }
        var todo by rememberSaveable(term.id, owner, stateSaver = todoSaver) { mutableStateOf<Todo?>(null) }
        var editing by rememberSaveable(term.id, owner, stateSaver = editSaver) { mutableStateOf<Change?>(null) }
        var searchOpen by rememberSaveable { mutableStateOf(false) }
        var termsOpen by rememberSaveable { mutableStateOf(false) }
        val rulePrefs = remember { rulePrefs(context) }
        fun keywords() = if (rulePrefs.getBoolean("enabled", false)) parseRules(rulePrefs.getString("words", "").orEmpty()) else emptyList()
        var words by remember { mutableStateOf(keywords()) }
        var filters by remember { mutableStateOf(recognitionRules(context)) }
        val filterScope = rememberCoroutineScope()
        androidx.compose.runtime.DisposableEffect(rulePrefs) {
            val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == FILTER_KEY) {
                    filters = recognitionRules(context)
                    AgendaReceiver.enqueue(context)
                    filterScope.launch { Reminders.refresh(context, suppressPast = true) }
                } else words = keywords()
            }
            rulePrefs.registerOnSharedPreferenceChangeListener(listener)
            onDispose { rulePrefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        var onboarding by rememberSaveable { mutableStateOf(showPermissionGuide(context)) }
        var permissionOpen by rememberSaveable { mutableStateOf(onboarding) }
        var widgetOpen by rememberSaveable { mutableStateOf(false) }
        var updateOpen by rememberSaveable { mutableStateOf(false) }
        var profileRoute by rememberSaveable { mutableStateOf<ProfileRoute?>(null) }
        val manageOpen = profileRoute == ProfileRoute.Notifications
        val schoolOpen = profileRoute == ProfileRoute.School
        var canvasSettingsOpen by rememberSaveable { mutableStateOf(false) }
        var settingsOpen by rememberSaveable { mutableStateOf(false) }
        val localDao = remember(noticesRequested) {
            if (noticesRequested) NoticesDatabase.get(context).noticeDao() else null
        }
        val deviceNotices = remember(localDao) {
            localDao?.observeNotices(DEVICE_SOURCE, DEVICE_ACCOUNT)
        }?.collectAsState(initial = emptyList())?.value.orEmpty()
        val scope = rememberCoroutineScope()
        val oneSettings = remember { onePrefs(context) }
        var account by remember { mutableStateOf(oneSettings.getString("account", null)) }
        val schoolNotices = remember(localDao, account) {
            account?.let { localDao?.observeNotices(ONE_SOURCE_ID, it) }
        }?.collectAsState(initial = null)?.value
        val flags = remember(localDao) { localDao?.flags() }?.collectAsState(initial = emptyList())?.value.orEmpty()
        var site by remember { mutableStateOf<CampusLink?>(null) }
        var original by remember { mutableStateOf<NoticeEntity?>(null) }
        var selectedNoticeId by rememberSaveable { mutableStateOf<Triple<String, String, String>?>(null) }
        val inboxNotices = remember(noticesState.notices, deviceNotices) { noticesState.notices + deviceNotices }
        val courses = remember(timetable) { timetable?.courses.orEmpty().map { it.name } }
        val board = key(store, account, noticesState.syncState?.accountKey) {
            val result by produceState(Inbox(), inboxNotices, noticesState.assignments, courses, edits, today, filters) {
                value = withContext(Dispatchers.Default) { inbox(inboxNotices, noticesState.assignments, courses, edits, rules = filters) }
            }
            result
        }
        val visibleDeviceNotices = remember(deviceNotices, board) { deviceNotices.filter(board::accepts).map(board::display) }
        val allNotices = remember(noticesState.notices, visibleDeviceNotices, schoolNotices, filters) {
            noticesState.notices.filter(filters::allows) + visibleDeviceNotices + schoolNotices.orEmpty()
        }
        val selectedNotice = allNotices.firstOrNull { it.identity == selectedNoticeId }
        val grouped = remember(board) {
            (board.messages + board.tasks.map { it.notices }).flatMap { group ->
                val originals = group.flatMap(board::originals)
                group.map { it.identity to originals }
            }.toMap()
        }
        fun markRead(item: NoticeEntity, read: Boolean) {
            scope.launch {
                val group = grouped[item.identity] ?: listOf(item)
                if (group.any { it.isRead != read }) {
                    updateMessages(context, group, if (read) "已读" else "未读")
                }
            }
        }
        var selectedAssignmentId by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
        val selectedAssignment = noticesState.assignments.firstOrNull { (it.accountKey to it.remoteId) == selectedAssignmentId }
        val channel = destination?.getStringExtra("channel")
        LaunchedEffect(destination, allNotices, noticesState.assignments, noticesState.loading, schoolNotices) {
            if (channel == null || noticesState.loading) return@LaunchedEffect
            if (channel == ONE_SOURCE_ID && account != null && schoolNotices == null) return@LaunchedEffect
            searchOpen = false
            val id = destination.getStringExtra("item")
            val owner = destination.getStringExtra("account")
            if (channel == "deadline") {
                selectedNoticeId = null
                selectedAssignmentId = noticesState.assignments.firstOrNull { it.accountKey == owner && it.remoteId == id }
                    ?.let { it.accountKey to it.remoteId }
            } else {
                selectedAssignmentId = null
                val target = allNotices.firstOrNull { it.sourceId == channel && it.accountKey == owner && it.remoteId == id }
                selectedNoticeId = target?.identity
                target?.let { markRead(it, true) }
            }
            consume()
        }
        LaunchedEffect(view, canvasSettingsOpen) {
            val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
            window.setSoftInputMode(
                if (canvasSettingsOpen) WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                else WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
            )
        }
        val schedule by produceState<ScheduleStartup>(ScheduleStartup.Loading, snapshots, today, term) {
            if (snapshots == null) return@produceState
            value = withContext(Dispatchers.Default) {
                ScheduleStartup.Ready(
                    timetable?.let { realScheduleDisplay(it, today, exams) }
                        ?: exams?.let { calendarScheduleDisplay(today, it, term) },
                )
            }
        }
        val loadedPlan = (schedule as? ScheduleStartup.Ready)?.display
        var styleVersion by remember(store) { mutableStateOf(0) }
        var dueDots by remember(store) { mutableStateOf(store.getBoolean("dueDots", true)) }
        var dataOpen by rememberSaveable { mutableStateOf(false) }
        var linkedDetail by remember { mutableStateOf(false) }
        var lookup by remember { mutableStateOf<ScheduleOccurrence?>(null) }
        var examHit by remember { mutableStateOf<com.toddvibeslop.tjinformationaggregation.school.model.Exam?>(null) }
        var undoPlan by remember(store) { mutableStateOf<List<Change>?>(null) }
        LaunchedEffect(undoPlan) {
            if (undoPlan != null) { kotlinx.coroutines.delay(9000); undoPlan = null }
        }
        val basePlan = remember(loadedPlan, today, term, styleVersion) {
            loadedPlan?.colored(store) ?: calendarScheduleDisplay(today, active = term)
        }
        LaunchedEffect(schedule is ScheduleStartup.Ready) {
            if (schedule is ScheduleStartup.Ready) noticesRequested = true
        }
        fun writeTask(id: String, item: Todo?) {
            edits = edits.filterNot { it.id == id } + listOfNotNull(item)
            store.saveTodos(edits)
            AgendaReceiver.enqueue(context)
            scope.launch { Reminders.refresh(context) }
        }
        var completionId by remember(store, account, noticesState.syncState?.accountKey, destination) {
            mutableStateOf<String?>(null)
        }
        fun setCompleted(row: TaskRow, done: Boolean) {
            val assignment = row.assignment
            if (row.task.cancelled || row.task.done == done || assignment?.completedByCanvas(System.currentTimeMillis()) == true) return
            if (assignment != null && assignment.canMarkComplete()) {
                noticesViewModel?.setAssignmentCompletion(assignment, done)
            } else {
                writeTask(row.task.id, row.task.copy(done = done))
            }
        }
        val taskActions = Tasks(board, { todo = it }) { row ->
            if (row.task.done) setCompleted(row, false)
            else completionId = row.task.id
        }
        val plan = remember(basePlan, changes, board.appointments) { basePlan.adjusted(changes + board.appointments) }
        val display = plan.takeIf { loadedPlan != null || plan.changes.isNotEmpty() }
        LaunchedEffect(snapshots, changes, term, schoolNotices, board.tasks, styleVersion) {
            if (snapshots != null) AgendaReceiver.enqueue(context)
        }
        LaunchedEffect(allNotices, noticesState.assignments) {
            if (allNotices.isNotEmpty() || noticesState.assignments.isNotEmpty()) withContext(Dispatchers.IO) {
                context.attachMarks()
            }
        }
        LaunchedEffect(term, courses, snapshots != null) {
            if (snapshots != null && Reminders.settings(context).getBoolean("enabled", false)) Reminders.refresh(context)
        }
        ReportDrawnWhen { schedule is ScheduleStartup.Ready }
        var subscriptionsOpen by remember { mutableStateOf(false) }
        var webTask by remember { mutableStateOf<WebPurpose?>(null) }
        LaunchedEffect(destination) {
            if (destination?.action in listOf("juji.schedule", "juji.tasks", "juji.bulletins")) {
                todo = null
                searchOpen = false
                termsOpen = false
                permissionOpen = false
                onboarding = false
                widgetOpen = false
                updateOpen = false
                settingsOpen = false
                profileRoute = null
                selectedNoticeId = null
                selectedAssignmentId = null
            }
        }
        val split = windowLayout.rail
        val captureBackdrop = !(((!split || linkedDetail) && (manageOpen || schoolOpen || selectedNotice != null || selectedAssignment != null)) ||
            dataOpen || lookup != null || examHit != null || todo != null || editing != null || searchOpen || termsOpen || permissionOpen || widgetOpen || updateOpen || canvasSettingsOpen || settingsOpen || site != null || webTask != null ||
            importState !is ImportState.Idle)
        val oneStatus = remember { OneStatus().apply { last = oneSettings.getLong("last", 0L); status = oneSettings.getString("health", "").orEmpty() } }
        val actions = NoticeActions(schoolNotices.orEmpty(), flags, channel, words, captureBackdrop, oneStatus,
            reading = selectedNotice?.identity.takeIf { split },
            onUpdated = { account = oneSettings.getString("account", null) }, onSchool = {
            if (it == null && oneStatus.waiting) oneStatus.present = true
            else {
                original = it
                site = CampusLink("教务公告", "1 系统", ONE_URL)
            }
        }, onChange = { items, action ->
            scope.launch {
                updateMessages(context, items.flatMap { grouped[it.identity] ?: listOf(it) }, action)
            }
        })
        val dueByDay = remember(board, dueDots) {
            if (!dueDots) emptyMap() else board.tasks.filter {
                val t = it.task
                t.kind == HOMEWORK && t.day != null && !t.cancelled && !t.done && t.review.isEmpty()
            }.groupBy { it.task.day!! }
        }
        val links = Links(allNotices, filters, dueByDay, { row ->
            lookup = null
            val a = row.assignment
            if (a != null) { linkedDetail = true; selectedAssignmentId = a.accountKey to a.remoteId }
            else todo = row.task
        }, {
            lookup = null
            linkedDetail = true
            selectedNoticeId = it.identity
            markRead(it, true)
        }, { key, tint ->
            store.edit().putString("tint:$key", tint).apply()
            styleVersion++
        }, { dataOpen = true }, { searchOpen = true }, { writeTask(it.id, it) })
        CompositionLocalProvider(LocalLinks provides links, LocalNotes provides store, LocalNoticeActions provides actions, LocalPlan provides plan,
            LocalTasks provides taskActions, LocalOriginal provides basePlan, LocalEdit provides { change ->
                if (change.id.startsWith("todo:")) todo = board.tasks.firstOrNull { "todo:" + it.task.id == change.id }?.task
                else editing = change
            }) {
        PromptHost {
        Box(Modifier.fillMaxSize().background(scheme.background)) {
            val profilePane: @Composable () -> Unit = {
                SecondaryPage(visible = manageOpen) {
                    NotificationSettings(noticesState, visibleDeviceNotices, onClose = { if (profileRoute == ProfileRoute.Notifications) profileRoute = null },
                        onCanvas = { canvasSettingsOpen = true })
                }
                SecondaryPage(visible = schoolOpen) {
                    val canUndoTimetable by viewModel.canUndoTimetable.collectAsState()
                    val canUndoExams by viewModel.canUndoExams.collectAsState()
                    SchoolManagementPage(
                        onClose = { if (profileRoute == ProfileRoute.School) profileRoute = null },
                        timetable = timetable,
                        exams = exams,
                        canUndoTimetable = canUndoTimetable,
                        canUndoExams = canUndoExams,
                        onLogin = { if (profileRoute == ProfileRoute.School) webTask = WebPurpose.LOGIN },
                        onVerifyLogin = { actions.onSchool(null) },
                        onImportTimetable = { if (profileRoute == ProfileRoute.School) webTask = WebPurpose.TIMETABLE },
                        onImportExam = { if (profileRoute == ProfileRoute.School) webTask = WebPurpose.EXAM },
                        onUndoTimetable = { viewModel.undo(com.toddvibeslop.tjinformationaggregation.school.model.ImportKind.TIMETABLE) },
                        onUndoExams = { viewModel.undo(com.toddvibeslop.tjinformationaggregation.school.model.ImportKind.EXAM) },
                        onOpenCanvasSettings = {
                            noticesRequested = true
                            canvasSettingsOpen = true
                        },
                        onSwitchAccount = {
                            if (viewModel.startNewAccount()) {
                                account?.let { Reminders.clear(context, it) }
                                oneSettings.edit().clear().apply()
                                account = null
                                oneStatus.finish()
                                oneStatus.status = ""
                                oneStatus.last = 0L
                                scope.launch {
                                    com.toddvibeslop.tjinformationaggregation.school.web.SchoolLoginStore(context).clear()
                                    CookieManager.getInstance().removeAllCookies { webTask = WebPurpose.LOGIN }
                                }
                            }
                        },
                    )
                }
            }
            val noticePane: @Composable () -> Unit = {
                SecondaryDestination(selectedNotice, "公告详情") { notice ->
                    NoticeDetailPage(
                        notice = notice,
                        onClose = { selectedNoticeId = null },
                        onToggleRead = { markRead(notice, !notice.isRead) },
                    )
                }
                SecondaryDestination(selectedAssignment, "作业详情") { assignment ->
                    AssignmentDetailPage(
                        assignment = assignment,
                        onClose = { selectedAssignmentId = null },
                    )
                }
            }
            CampusContent(
                profilePane = if (split && (manageOpen || schoolOpen)) profilePane else null,
                noticePane = if (split && !linkedDetail && !searchOpen && (selectedNotice != null || selectedAssignment != null)) noticePane else null,
                clearNotice = { selectedAssignmentId = null; selectedNoticeId = null },
                clearProfile = { profileRoute = null },
                display = display,
                loading = schedule is ScheduleStartup.Loading,
                today = today,
                onOpenTimetable = { if (profileRoute == null) webTask = WebPurpose.TIMETABLE },
                onOpenExam = { if (profileRoute == null) webTask = WebPurpose.EXAM },
                onOpenSchool = { profileRoute = ProfileRoute.School },
                onManage = { noticesRequested = true; profileRoute = ProfileRoute.Notifications },
                fromWidget = destination?.takeIf { it.action == "juji.schedule" },
                onHandled = consume,
                onSearch = { selectedAssignmentId = null; selectedNoticeId = null; searchOpen = true },
                onWidgets = { widgetOpen = true },
                onPermissions = { permissionOpen = true },
                onUpdate = { updateOpen = true },
                onOpenSettings = { settingsOpen = true },
                noticesState = noticesState,
                onOpenSite = { site = it },
                onSyncNotices = { noticesViewModel?.syncNow() },
                onOpenNotice = { item ->
                    selectedAssignmentId = null
                    selectedNoticeId = item.identity
                    markRead(item, true)
                },
                onOpenAssignment = { remoteId -> selectedNoticeId = null; selectedAssignmentId = noticesState.assignments.firstOrNull { it.remoteId == remoteId }?.let { it.accountKey to remoteId } },
                onOpenCanvasSettings = {
                    noticesRequested = true
                    profileRoute = null
                    canvasSettingsOpen = true
                },
                onInitializeNotices = { noticesRequested = true },
                captureBackdrop = captureBackdrop,
                covered = !captureBackdrop && importState is ImportState.Idle,
                onDismissNoticeMessage = { noticesViewModel?.dismissMessage() },
            )
            if (!split) profilePane()
            SecondaryPage(visible = canvasSettingsOpen) {
                CanvasSettingsPage(
                    state = noticesState,
                    onOpenSubscriptions = { subscriptionsOpen = true },
                    onSync = { noticesViewModel?.syncNow() },
                    onRemoveCredential = { noticesViewModel?.removeCredential() },
                    onDismissMessage = { noticesViewModel?.dismissMessage() },
                    onClose = { canvasSettingsOpen = false },
                )
            }
            SecondaryPage(visible = subscriptionsOpen) {
                CanvasSubscriptionsPage(onClose = { subscriptionsOpen = false }, onSubscribe = {
                    subscriptionsOpen = false
                    canvasSettingsOpen = false
                    profileRoute = null
                    noticesViewModel?.subscribe(it)
                })
            }
            SecondaryPage(visible = settingsOpen) {
                CalendarSettings(term, { termsOpen = true }, onClose = { settingsOpen = false })
            }
            SecondaryPage(visible = termsOpen) {
                TermPage(term, onSelect = { next ->
                    if (viewModel.selectTerm(next)) {
                        termsOpen = false
                        settingsOpen = false
                        true
                    } else false
                }, close = { termsOpen = false })
            }
            SecondaryPage(visible = permissionOpen) {
                PermissionPage(onboarding) {
                    permissionOpen = false
                    onboarding = false
                }
            }
            SecondaryPage(visible = widgetOpen) { WidgetPage(plan) { widgetOpen = false } }
            SecondaryPage(visible = dataOpen) {
                DataPage(owner, dueDots, { dueDots = it; store.edit().putBoolean("dueDots", it).apply() }) { dataOpen = false }
            }
            SecondaryPage(visible = updateOpen) { UpdatePage { updateOpen = false } }
            SecondaryPage(visible = searchOpen) {
                SearchPage(allNotices, noticesState.assignments, { lookup = it }, { examHit = it }, { link ->
                    if (link.external) runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link.url))) }
                    else site = link
                }, openNotice = {
                    selectedNoticeId = it.identity
                    markRead(it, true)
                }, openTask = { selectedAssignmentId = it.accountKey to it.remoteId }, close = { searchOpen = false })
            }
            SecondaryDestination(lookup, "日程详情") { hit ->
                SecondaryScreen("日程详情", { lookup = null }, 16.dp) { LessonDetails(hit, { lookup = null }, true, embedded = true) }
            }
            SecondaryDestination(examHit, "考试") { exam ->
                SecondaryScreen(exam.courseName, { examHit = null }, 16.dp) {
                    listOf(exam.startAt.replace('T', ' '), exam.endAt.replace('T', ' '), exam.location, exam.status, exam.note.orEmpty())
                        .filter { it.isNotBlank() }.forEach { top.yukonga.miuix.kmp.basic.Text(it, color = scheme.onSurface) }
                }
            }
            SecondaryDestination(editing, "课程调整") { draft ->
                EditPlan(plan, draft, { editing = null }) { next ->
                    undoPlan = changes
                    changes = next.filterNot { it.id.startsWith("todo:") }
                    store.saveChanges(changes)
                    editing = null
                }
            }
            if (!split || searchOpen || linkedDetail) noticePane()
            LaunchedEffect(selectedNoticeId, selectedAssignmentId) {
                if (selectedNoticeId == null && selectedAssignmentId == null) linkedDetail = false
            }
            SecondaryDestination(todo, "待办编辑") { draft ->
                EditTodo(draft, { todo = null }) { item ->
                    writeTask(draft.id, item)
                    todo = null
                }
            }
            when (val state = importState) {
                is ImportState.Preview -> ImportPreviewOverlay(
                    pending = state.pending,
                    onConfirm = viewModel::confirmPreview,
                    onCancel = viewModel::cancelPreview,
                )
                is ImportState.Submitting -> ImportSubmittingOverlay()
                is ImportState.Completed, is ImportState.Failed -> ImportResultOverlay(
                    state = state,
                    onDismiss = viewModel::dismissResult,
                )
                else -> Unit
            }
            SecondaryDestination(site, "校园服务") { link ->
                SchoolWebScreen(WebPurpose.LOGIN, viewModel, onClose = {
                    account = oneSettings.getString("account", null)
                    val updated = oneSettings.getLong("last", 0L)
                    if (updated > oneStatus.last) oneStatus.status = ""
                    oneStatus.last = updated
                    site = null
                    original = null
                }, announcement = original, site = link)
            }
            SecondaryDestination(webTask, "学校网页") { purpose ->
                SchoolWebScreen(purpose, viewModel, onClose = { webTask = null })
            }
            if (schedule is ScheduleStartup.Ready) {
                OneRefresh(actions)
                if (!onboarding) AutoCheckUpdates()
            }
            undoPlan?.let { previous ->
                HyperChip("日程已更新  ·  撤销", Modifier.align(androidx.compose.ui.Alignment.BottomCenter)
                    .navigationBarsPadding().padding(bottom = 100.dp), ChipAction.Primary) {
                    changes = previous
                    store.saveChanges(previous)
                    undoPlan = null
                }
            }
            completionId?.let { id ->
                val target = board.completionTarget(id)
                if (target == null) {
                    LaunchedEffect(id) { completionId = null }
                } else {
                    CompletionDialog(target, dismiss = { completionId = null }) {
                        if (completionId == id) {
                            completionId = null
                            setCompleted(target, true)
                        }
                    }
                }
            }
        }
        }
        }
    }
}

private enum class ProfileRoute { School, Notifications }

private sealed interface ScheduleStartup {
    data object Loading : ScheduleStartup
    data class Ready(val display: ScheduleDisplay?) : ScheduleStartup
}

private val pageIn = tween<Float>(390, easing = CubicBezierEasing(.24f, .12f, .22f, 1f))
private val pageOut = tween<Float>(290, easing = CubicBezierEasing(.30f, 0f, .25f, 1f))

@Composable
internal fun Modifier.behindPage(covered: Boolean): Modifier {
    val depth = animateFloatAsState(if (covered) 1f else 0f, if (covered) pageIn else pageOut, label = "前页退让")
    return graphicsLayer { translationX = -size.width * .23f * depth.value }
}

// A full-width opaque sheet with a dimmed parent and a rounded leading edge.
@Composable
private fun AnimatedVisibilityScope.PageSurface(content: @Composable () -> Unit) {
    val progress = transition.animateFloat(transitionSpec = {
        if (targetState == EnterExitState.Visible) pageIn else pageOut
    }, label = "页面推进") { if (it == EnterExitState.Visible) 1f else 0f }
    val corners = RoundedCornerShape(48.dp)
    Box(Modifier.fillMaxSize().pageInput(transition.targetState == EnterExitState.Visible)
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = progress.value * .38f }.background(Color.Black))
        Box(Modifier.fillMaxSize().graphicsLayer {
            val t = progress.value
            translationX = (1f - t) * size.width
            clip = t < 1f
            shape = corners
        }.background(scheme.background)) { content() }
    }
}

@Composable
internal fun <T : Any> SecondaryDestination(page: T?, label: String, content: @Composable (T) -> Unit) {
    AnimatedContent(
        targetState = page,
        contentKey = { it != null },
        transitionSpec = { (EnterTransition.None togetherWith ExitTransition.None).using(null) },
        label = label,
    ) { item ->
        if (item != null) PageSurface { content(item) }
    }
}

// A leaving page remains composed until its slide ends. Intercept taps before its old controls see them.
internal fun Modifier.pageInput(active: Boolean): Modifier = if (active) this else pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.forEach { it.consume() }
        }
    }
}

@Composable
internal fun SecondaryPage(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(visible, enter = EnterTransition.None, exit = ExitTransition.None) {
        PageSurface(content)
    }
}

@Composable
private fun CampusPager(
    pager: PagerState, vertical: Boolean, modifier: Modifier, userScrollEnabled: Boolean,
    content: @Composable (Int) -> Unit,
) {
    // Vertical gestures belong to the timetable or lists. The rail drives the outer vertical pager.
    if (vertical) {
        VerticalPager(pager, modifier.statusBarsPadding().navigationBarsPadding().clipToBounds(), userScrollEnabled = false) { content(it) }
    } else {
        HorizontalPager(pager, modifier, userScrollEnabled = userScrollEnabled,
            flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = Motion.paging)) { content(it) }
    }
}

@Composable
private fun CampusContent(
    profilePane: (@Composable () -> Unit)?,
    noticePane: (@Composable () -> Unit)?,
    clearNotice: () -> Unit,
    clearProfile: () -> Unit,
    display: ScheduleDisplay?,
    loading: Boolean,
    today: LocalDate,
    onOpenTimetable: () -> Unit,
    onOpenExam: () -> Unit,
    onOpenSchool: () -> Unit,
    onManage: () -> Unit,
    fromWidget: android.content.Intent?,
    onHandled: () -> Unit,
    onSearch: () -> Unit,
    onWidgets: () -> Unit,
    onPermissions: () -> Unit,
    onUpdate: () -> Unit,
    onOpenSettings: () -> Unit,
    noticesState: NoticesUiState,
    onOpenSite: (CampusLink) -> Unit,
    onSyncNotices: () -> Unit,
    onOpenNotice: (NoticeEntity) -> Unit,
    onOpenAssignment: (String) -> Unit,
    onOpenCanvasSettings: () -> Unit,
    onInitializeNotices: () -> Unit,
    captureBackdrop: Boolean,
    covered: Boolean,
    onDismissNoticeMessage: () -> Unit,
) {
    val channel = LocalNoticeActions.current.channel
    val pager = rememberPagerState(initialPage = if (channel != null) 1 else 0) { Section.entries.size }
    LaunchedEffect(channel) { if (channel != null) pager.scrollToPage(1) }
    val weeks = key(display?.key) {
        rememberPagerState(initialPage = (display?.homeWeek ?: 1) - 1) { display?.totalWeeks ?: 1 }
    }
    var courseView by rememberSaveable { mutableStateOf(CourseView.Week) }
    val edit = LocalEdit.current
    val currentPlan = LocalPlan.current
    var tool by rememberSaveable(currentPlan?.firstMonday) { mutableStateOf<ScheduleMenuAction?>(null) }
    var selectedDay by rememberSaveable { androidx.compose.runtime.mutableIntStateOf(today.dayOfWeek.value) }
    LaunchedEffect(fromWidget, loading) {
        if (!loading && fromWidget != null) {
            pager.scrollToPage(0)
            courseView = CourseView.Week
            weeks.scrollToPage((display?.homeWeek ?: 1) - 1)
            onHandled()
        }
    }
    val layout = windowLayout
    var selected by remember(display?.key, display?.changes) { mutableStateOf<ScheduleOccurrence?>(null) }
    var dismissing by remember { mutableStateOf(false) }
    val blur by animateDpAsState(if (captureBackdrop && !layout.tablet && selected != null && !dismissing) 12.dp else 0.dp, Motion.settle())
    val layer = rememberGraphicsLayer()
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var menu by remember { mutableStateOf<HeaderMenu?>(null) }
    var favoriteAction by remember { mutableStateOf<ScheduleMenuAction?>(null) }
    var closing by remember { mutableStateOf(false) }
    val rail = layout.rail
    LaunchedEffect(weeks.settledPage, courseView, pager.settledPage) {
        if (layout.tablet) selected = null
    }
    BackHandler(layout.tablet && selected != null && menu == null && captureBackdrop) { selected = null }
    LaunchedEffect(pager.settledPage, rail) {
        if (rail && channel == null) {
            if (pager.settledPage != Section.Notices.ordinal) clearNotice()
            if (pager.settledPage != Section.Profile.ordinal) clearProfile()
        }
    }
    val compact = rail || with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp() < 560.dp
    }
    Box(Modifier.fillMaxSize().behindPage(covered || tool != null).background(scheme.background).then(
        if (blur.value >= .5f) Modifier.blur(blur) else Modifier)) {
        CampusPager(
            pager, rail,
            Modifier.fillMaxSize()
                .then(if (captureBackdrop) Modifier else Modifier.clearAndSetSemantics {})
                .capture(layer) {
                    (!rail || menu != null) && !loading && captureBackdrop && !pager.isScrollInProgress && !weeks.isScrollInProgress
                },
            userScrollEnabled = menu == null && favoriteAction == null && pager.settledPage != 0,
        ) { index ->
            val section = Section.entries[index]
            val pane = when (section) {
                Section.Notices -> noticePane
                Section.Profile -> profilePane
                else -> null
            }
            Row(Modifier.fillMaxSize().padding(start = if (rail) railWidth else 0.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                when (section) {
                    Section.Schedule -> {
                        if (loading) {
                            Spacer(Modifier.fillMaxSize())
                        } else if (display == null) {
                            Placeholder(Section.Schedule, compact = true)
                        } else {
                            if (courseView == CourseView.Overview) {
                                ScheduleOverview(display) { selected = it }
                            } else {
                                Schedule(display, weeks, today, courseView, selectedDay, { selectedDay = it }, selected?.entry?.id.takeIf { layout.tablet }) { selected = it }
                            }
                        }
                    }
                    Section.Notices -> NoticesPage(
                        onSearch = onSearch,
                        compact = true,
                        onFilterChange = clearNotice,
                        state = noticesState,
                        onSync = onSyncNotices,
                        onOpenNotice = onOpenNotice,
                        onOpenAssignment = onOpenAssignment,
                        onOpenCanvasSettings = onOpenCanvasSettings,
                        onInitialize = onInitializeNotices,
                        onDismissMessage = onDismissNoticeMessage,
                    )
                    Section.More -> CampusDirectory(compact, onOpenSite, favoriteAction, onClose = { favoriteAction = null }) {
                        if (!pager.isScrollInProgress) {
                            anchor = it
                            menu = HeaderMenu.Directory
                        }
                    }
                    Section.Profile -> ProfilePage(compact, onWidgets, onPermissions, onUpdate, onOpenSchool = onOpenSchool, onManage = onManage, inline = pane != null)
                }
                if (section == Section.Schedule) CampusHeader(
                    section, compact, weeks, menu != null,
                    homeWeek = display?.homeWeek ?: 1, badge = display?.badge.orEmpty(),
                    examWeeks = display?.examWeeks ?: IntRange.EMPTY, showWeek = display != null,
                    courseView = courseView, onCloseOverview = { courseView = CourseView.Week },
                    add = {
                        val plan = currentPlan ?: return@CampusHeader
                        val week = if (courseView == CourseView.Overview || display == null) plan.homeWeek else weeks.currentPage + 1
                        val day = if (courseView == CourseView.Day) selectedDay else today.dayOfWeek.value
                        selected = null
                        edit(personal(plan.firstMonday.plusWeeks(week - 1L).plusDays(day - 1L)))
                    },
                ) { kind, bounds ->
                    if (!pager.isScrollInProgress) {
                        anchor = bounds
                        menu = kind
                    }
                }
            }
            if (section == Section.Schedule && layout.tablet) {
                val available = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
                val width = (available * .27f).coerceIn(228.dp, 296.dp)
                AnimatedVisibility(selected != null,
                    enter = expandHorizontally(expandFrom = Alignment.End, animationSpec = Motion.settle()) + fadeIn(Motion.settle()),
                    exit = shrinkHorizontally(shrinkTowards = Alignment.End, animationSpec = Motion.release()) + fadeOut(Motion.release())) {
                    val current = selected
                    var last by remember { mutableStateOf(current) }
                    LaunchedEffect(current) { if (current != null) last = current }
                    Row(Modifier.width(width).fillMaxHeight().statusBarsPadding()
                        .padding(top = 12.dp, bottom = if (rail) 12.dp else 88.dp)) {
                        Spacer(Modifier.width(1.dp).fillMaxHeight().background(scheme.onSurface.copy(alpha = .10f)))
                        Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            (current ?: last)?.let { item ->
                                key(item.entry.id) { LessonDetails(item, { selected = null }, editable = courseView != CourseView.Overview) }
                            }
                        }
                    }
                }
            }
            if (pane != null) {
                Spacer(Modifier.statusBarsPadding().navigationBarsPadding().padding(vertical = 22.dp)
                    .width(1.dp).fillMaxHeight().background(scheme.onSurface.copy(alpha = .09f)))
                Box(Modifier.weight(if (section == Section.Profile) 1.65f else 1.2f).fillMaxHeight()) {
                    pane()
                }
            }
            }
        }
        AnimatedVisibility(captureBackdrop && favoriteAction == null,
            modifier = Modifier.align(if (rail) Alignment.CenterStart else Alignment.BottomCenter),
            enter = fadeIn(Motion.settle()), exit = fadeOut(Motion.release())) {
            Box(if (rail) Modifier.fillMaxHeight().width(railWidth).background(scheme.background) else Modifier.padding(
                bottom = maxOf(24.dp, WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
            )) {
                if (rail) {
                    Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(1.dp)
                        .background(scheme.onSurface.copy(.09f)))
                    Box(Modifier.fillMaxSize().systemBarsPadding().padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center) { CampusDock(layer, pager, !loading) }
                } else CampusDock(layer, pager, !loading)
            }
        }
        if (captureBackdrop) {
            menu?.let { kind ->
                ScheduleMenu(kind, layer, anchor, closing, courseView, overviewAvailable = display != null, dismiss = { closing = true }) { action ->
                    menu = null
                    closing = false
                    when (action) {
                        ScheduleMenuAction.AddFavorite, ScheduleMenuAction.ManageFavorites -> favoriteAction = action
                        ScheduleMenuAction.Free, ScheduleMenuAction.Review -> { selected = null; tool = action }
                        ScheduleMenuAction.ImportCourses -> onOpenTimetable()
                        ScheduleMenuAction.ImportExams -> onOpenExam()
                        ScheduleMenuAction.CourseSettings -> onOpenSettings()
                        ScheduleMenuAction.Overview -> if (display != null) { courseView = CourseView.Overview }
                        ScheduleMenuAction.Week -> courseView = CourseView.Week
                        ScheduleMenuAction.Day -> courseView = CourseView.Day
                        null -> Unit
                    }
                }
            }
        }
    }
    if (currentPlan != null) SecondaryDestination(tool, "日程工具") { active ->
        if (active == ScheduleMenuAction.Free) {
            val week = if (display == null) currentPlan.homeWeek else weeks.currentPage + 1
            val day = if (courseView == CourseView.Day) selectedDay else today.dayOfWeek.value
            AvailabilityPage(currentPlan, currentPlan.firstMonday.plusWeeks(week - 1L).plusDays(day - 1L)) { tool = null }
        } else RevisionPage(currentPlan) { tool = null }
    }
    if (!layout.tablet) selected?.let { item ->
        LessonSheet(item, dismissing, courseView != CourseView.Overview, close = { dismissing = true }) {
            selected = null
            dismissing = false
        }
    }
}

@Composable
private fun Placeholder(section: Section, compact: Boolean) {
    val colors = MiuixTheme.colorScheme
    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(top = if (compact) 56.dp else 124.dp, bottom = 80.dp),
    ) {
        Spacer(Modifier.weight(1f))
        Column(
            Modifier.fillMaxWidth().padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val paper = RoundedCornerShape(16.dp)
            Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(54.dp).rotate(-12f).offset((-6).dp, (-5).dp)
                        .background(colors.secondaryContainer.copy(alpha = .52f), paper),
                )
                Box(
                    Modifier.size(56.dp).offset(6.dp, 3.dp).rotate(7f)
                        .background(colors.surfaceContainer.copy(alpha = .95f), paper)
                        .border(1.dp, colors.onSurface.copy(alpha = .06f), paper),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(section.icon(), null, Modifier.size(32.dp), tint = colors.onSurfaceVariantSummary)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                section.headline,
                style = MiuixTheme.textStyles.main,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
            if (section.hint.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    section.hint,
                    style = MiuixTheme.textStyles.body2,
                    color = colors.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.weight(1.25f))
    }
}