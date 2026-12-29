package com.toddvibeslop.tjinformationaggregation.notices

import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek

internal const val HOMEWORK = "作业"
internal const val MEETING = "会议"
internal const val TALK = "讲座"
internal const val OTHER = "其他"

internal data class Recognition(val kind: String?, val title: String, val day: String? = null,
    val time: String? = null, val end: String? = null, val place: String = "", val course: String = "")

private val sensitive = Regex("""验证码|动态口令|登录密码|支付密码|银行卡号|身份[证證]号|一次性密码|\b(?:otp|verification code)\b""", RegexOption.IGNORE_CASE)
internal fun sensitiveChat(text: String) = sensitive.containsMatchIn(text)

private val atAll = Regex("""@(?:全体成员|所有人|全体|大家)|\[群公告]|【群公告】""")
private val noise = Regex("诈骗|被骗|反诈|不转账|作业.{0,6}(收到|收齐|已批改)|结课感言|随时联系我|祝.{0,8}一切顺利|成绩已发布|已提交成功|已完成作业|无需提交|不用交")
private val teacher = Regex("老师|教师|辅导员|助教|班长|学委|学习委员|教授|\\bTA\\b", RegexOption.IGNORE_CASE)
private val meeting = Regex("见面会|班会|组会|开会|例会|研讨会|大会|会议(?!号|室|链接|密码)|答辩会|宣讲会|座谈会")
private val lecture = Regex("讲座|报告会|公开课|小班课|习题课|专题讲解|学术沙龙|学术论坛|主讲人")
private val activity = Regex("召开|参加|开展|举办|举行|出席|主题|地点|邀请|准时|安排|通知|时间|定于|主讲")
// An invitation is useful to read, but it isn't a commitment to attend.
private val invitation = Regex(
    "欢迎|自愿|自选参加|自由参加|自由报名|自行决定|可去可不去|可参加可不参加|非强制|不强制|非必须|不作要求|" +
        "感兴趣|有兴趣|有意向|有意参加|有意报名|有空的|有时间的|有需要的|有意愿|按需参加|酌情参加|可自行报名"
)
private val requiredAttendance = Regex(
    "(?<!不)(?<!非)(?:务必|必须|应当|要求全体|全体.{0,6}(?:均须|须|需)).{0,10}(?:参加|出席|到场|到会|参会|签到)|不得缺席|无故缺席.{0,8}(?:扣|记)"
)
private val assignment = Regex("作业|课后任务|任务点|实验报告|练习题|论文|预习|小组.{0,16}(展示|介绍|准备)|每组请|填写问卷|完成.{0,6}问卷|上交|交到|提交.{0,6}(报告|材料|文件)|PPT发群",RegexOption.IGNORE_CASE)
private val action = Regex("发布|截止|截至|提交|布置|上交|完成|请|下节课|准备|预习|展示|填写|发群|交到|务必|记得|按时|上传|前交|要交|需交")
private val bulletin = Regex("期末测试|考试安排|考试通知|考试时间|准考证|考场|座位安排|选课|补选|调课|停课|换教室|雨天课|课程安排|课件已|报名链接|岗位查询|义务劳动|奖学金|课程通知|补课|招募|项目.{0,50}申请|申请.{0,20}项目")
private val stripLink = Regex("""https?://\S+""",RegexOption.IGNORE_CASE)
private val timeLabel = Regex("""(?:活动时间|会议时间|讲座时间|时间|截止日期|截止)\s*[:：为]\s*([^\n，。；]{2,80})""")
private val calendarDate = Regex("""(?<!\d)(?:(20\d\d)[年./-])?(1[0-2]|0?[1-9])[月./-](3[01]|[12]\d|0?[1-9])(?!\d)(?:日|号)?""")
private val weekday = Regex("""(下下|下|本|这)?(?:星期|周|礼拜)([一二三四五六日天])""")
private val clock = Regex("""(凌晨|早上|上午|中午|下午|傍晚|晚上|今晚|明晚|晚)?\s{0,4}(?<!\d)([01]?\d|2[0-3]|十二|十一|十|[一二三四五六七八九])(?:[:：]([0-5]\d)|[点时](半|[0-5]?\d分?)?)(?!\d)""")
private val place = Regex("""(?:地点|地址|教室|会场)\s*[:：为]\s*([^\n，。；,]{2,36})|(?:在|前往|去)([一-龥a-zA-Z0-9 -]{2,20}(?:楼|馆|厅|室|教|校区)[\da-zA-Z一二三四五六七八九 室]{0,10})""")
private val cancel = Regex("取消|延期另行|暂缓|暂停|已结束|结束了|回顾|纪要|圆满|无需参加|录播|回放")
private val question = Regex("""[？?]|吗$|几点交|有人知道|哪位有""")
private val instruction = Regex("请.{0,12}(提交|上交|交齐|填写|完成)")
private val revised = Regex("取消|延期|改期|暂停")
private val schoolTopic = Regex("课件|上课|通知|报名|查收|考试|讲义|签到")
private val sentences = Regex("[。！!，,；\\n]")
private val leading = Regex("""^(?:各位同学(?:们)?好?|同学们好|大家好|请大家|通知|转发|请各位同学|[，,。！!：:\s]){1,32}""")

private fun readDay(text: String, base: LocalDate): LocalDate? {
    val explicit = calendarDate.findAll(text).firstOrNull {
        it.groupValues[1].isNotEmpty() || it.value.any { c -> c in "月日号" } ||
            text.getOrNull(it.range.last + 1) !in listOf('节','周','分','章','页','题',':','：','点','时')
    }
    if (explicit != null) {
        val (year,m,d) = explicit.destructured
        return runCatching {
            val day = LocalDate.of(year.toIntOrNull() ?: base.year, m.toInt(), d.toInt())
            if (year.isEmpty() && base.monthValue == 12 && day.monthValue == 1) day.plusYears(1) else day
        }.getOrNull()
    }
    if ("后天" in text) return base.plusDays(2)
    if ("明天" in text || "明晚" in text || "明早" in text) return base.plusDays(1)
    if ("今天" in text || "今晚" in text || "今早" in text) return base
    val (week, day) = weekday.find(text)?.destructured ?: return null
    val dow = DayOfWeek.of(("一二三四五六日天".indexOf(day) + 1).coerceAtMost(7))
    if (week.isEmpty()) return base.with(TemporalAdjusters.nextOrSame(dow))
    return base.with(dow).plusWeeks(week.count { it == '下' }.toLong())
}

private fun readClock(match: MatchResult, afternoon: Boolean = false): LocalTime {
    val (period, h, m, alt) = match.destructured
    var hour = h.toIntOrNull() ?: when (h) {
        "十二" -> 12
        "十一" -> 11
        else -> "一二三四五六七八九十".indexOf(h) + 1
    }
    if (hour in 1..11 && (period in listOf("下午","傍晚","晚上","今晚","明晚","晚") ||
            (period.isBlank() && afternoon) || (period == "中午" && hour <= 2))) hour += 12
    if (hour == 12 && period == "凌晨") hour = 0
    return LocalTime.of(hour, m.toIntOrNull() ?: if (alt == "半") 30 else alt.removeSuffix("分").toIntOrNull() ?: 0)
}

// Chat is opt-in. A sender or a course match alone must never make a conversation eligible.
internal fun recognize(body: String, base: LocalDate, group: String = "", sender: String = "",
                       courses: List<String> = emptyList(), chat: Boolean = false): Recognition? {
    val raw = body.take(5000).replace(stripLink, "链接").replace('\u2005',' ').trim()
    val text = raw.replace(atAll, "").replace(leading, "").trim()
    if (text.isEmpty() || (chat && sensitiveChat(text))) return null
    val course = courses.firstOrNull {
        it.length >= 2 && (group.contains(it,true) || text.contains(it,true) || sender.contains(it,true))
    }.orEmpty()
    val context = (if (course.isNotEmpty()) 2 else 0) + (if (teacher.containsMatchIn(sender)) 2 else 0) +
        (if (atAll.containsMatchIn(raw) || "同学" in raw) 1 else 0)
    val whenLine = timeLabel.find(text)?.groupValues?.get(1)
    val schedule = whenLine ?: text
    val day = readDay(schedule, base) ?: if (whenLine != null) readDay(text,base) else null
    val first = clock.find(schedule)
    val nameContext = teacher.containsMatchIn(group) || teacher.containsMatchIn(sender) || course.isNotEmpty()
    val groupMeeting = nameContext && meeting.containsMatchIn(group) && activity.containsMatchIn(text)
    val practiceOffer = "习题课" in text && ("报名" in text || "欢迎" in text)
    val groupLecture = nameContext && lecture.containsMatchIn(group) && activity.containsMatchIn(text)
    val dated = day != null || first != null
    val event = activity.containsMatchIn(raw) || dated || context >= 2
    val negative = noise.containsMatchIn(text) || question.containsMatchIn(text.takeLast(18))
    val candidate = when {
        negative || cancel.containsMatchIn(text) -> null
        practiceOffer || groupLecture && dated -> TALK
        groupMeeting && dated -> MEETING
        lecture.containsMatchIn(text) && event -> TALK
        meeting.containsMatchIn(text) && event -> MEETING
        assignment.containsMatchIn(text) && (action.containsMatchIn(text) || dated || context >= 2 || !chat) -> HOMEWORK
        nameContext && instruction.containsMatchIn(text) -> OTHER
        else -> null
    }
    val practiceClass = "习题课" in text || (groupLecture && "习题课" in group)
    val optional = !practiceClass && (candidate == MEETING || candidate == TALK) &&
        invitation.containsMatchIn(text) && !requiredAttendance.containsMatchIn(text)
    val kind = candidate.takeUnless { optional }
    if (chat && kind == null && !optional && (negative || !(bulletin.containsMatchIn(text) ||
        (revised.containsMatchIn(text) && (lecture.containsMatchIn(text) || meeting.containsMatchIn(text))) ||
        context >= 2 && schoolTopic.containsMatchIn(text)))) return null

    val start = first?.let { readClock(it) }
    val end = if (first != null && start != null) {
        val rest = schedule.substring(first.range.last + 1)
        clock.find(rest)?.takeIf { rest.take(it.range.first).trim() in setOf("-", "–", "—", "~", "～", "至", "到") }
            ?.let { readClock(it, start.hour >= 12) }?.takeIf { it > start }
    } else null
    val room = place.find(text)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    val lines = text.split(sentences).map { it.trim() }.filter { it.length > 2 }
    val subject = when(kind) { TALK -> lecture; MEETING -> meeting; HOMEWORK -> assignment; else -> bulletin }
    val title = lines.firstOrNull { subject.containsMatchIn(it) } ?: lines.firstOrNull() ?: text
    return Recognition(kind, title.take(64), day?.toString(), start?.toString(), end?.toString(), room, course)
}
