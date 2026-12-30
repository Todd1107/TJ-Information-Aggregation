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

internal val atAll = Regex("""@(?:全体成员|所有人|全体|大家)|\[群公告]|【群公告】""")
private val noise = Regex("诈骗|被骗|反诈|不转账|作业.{0,6}(收到|收齐|已批改)|结课感言|随时联系我|祝.{0,8}一切顺利|成绩已发布|已提交成功|已完成作业|无需提交|不用交")
internal val teacher = Regex("老师|教师|辅导员|助教|班长|学委|学习委员|教授|\\bTA\\b", RegexOption.IGNORE_CASE)
internal val meeting = Regex("见面会|班会|组会|开会|例会|研讨会|大会|会议(?!号|室|链接|密码)|答辩会|宣讲会|座谈会")
internal val lecture = Regex("讲座|报告会|公开课|小班课|习题课|专题讲解|学术沙龙|学术论坛|主讲人")
private val activity = Regex("召开|参加|开展|举办|举行|出席|主题|地点|邀请|准时|安排|通知|时间|定于|主讲")
// An invitation is useful to read, but it isn't a commitment to attend.
private val invitation = Regex(
    "欢迎|自愿|自选参加|自由参加|自由报名|自行决定|可去可不去|可参加可不参加|非强制|不强制|非必须|不作要求|" +
        "感兴趣|有兴趣|有意向|有意参加|有意报名|有空的|有时间的|有需要的|有意愿|按需参加|酌情参加|可自行报名"
)
private val requiredAttendance = Regex(
    "(?<!不)(?<!非)(?:务必|必须|应当|要求全体|全体.{0,6}(?:均须|须|需)).{0,10}(?:参加|出席|到场|到会|参会|签到)|不得缺席|无故缺席.{0,8}(?:扣|记)"
)
internal val assignment = Regex("作业|课后任务|任务点|实验报告|练习题|论文|预习|小组.{0,16}(展示|介绍|准备)|每组请|填写问卷|完成.{0,6}问卷|上交|交到|提交.{0,6}(报告|材料|文件)|PPT发群",RegexOption.IGNORE_CASE)
private val action = Regex("发布|截止|截至|提交|布置|上交|完成|请|下节课|准备|预习|展示|填写|发群|交到|务必|记得|按时|上传|前交|要交|需交")
private val bulletin = Regex("期末测试|考试安排|考试通知|考试时间|准考证|考场|座位安排|选课|补选|调课|停课|换教室|雨天课|课程安排|课件已|报名链接|岗位查询|义务劳动|奖学金|课程通知|补课|招募|项目.{0,50}申请|申请.{0,20}项目")
private val stripLink = Regex("""https?://\S+""",RegexOption.IGNORE_CASE)
private val deadlineLabel = Regex("""(?:截止时间|截止日期|提交期限|最晚提交时间|截止)\s*[:：为]\s*([^\n，。；]{2,80})""")

// An explicit deadline can continue in the next chat fragment. Never take an earlier opening time.
private fun deadlineText(text: String): String? {
    val match = deadlineLabel.find(text) ?: return null
    val line = match.groupValues[1]
    if (clock.containsMatchIn(line)) return line
    val rest = text.drop(match.range.last + 1).trimStart()
    if (rest.isEmpty()) return line
    val next = rest.substringBefore('\n').trimStart('，', '。', '；', ' ').removePrefix("时间：").trim()
    return if (clock.find(next)?.range?.first == 0) "$line $next" else line
}
private val timeLabel = Regex("""(?:活动时间|会议时间|讲座时间|时间|截止日期|截止)\s*[:：为]\s*([^\n，。；]{2,80})""")
private val calendarDate = Regex("""(?<!\d)(?:(20\d\d)[年./-])?(1[0-2]|0?[1-9])[月./-](3[01]|[12]\d|0?[1-9])(?!\d)(?:日|号)?""")
private val weekday = Regex("""(下下|下|本|这)?(?:星期|周|礼拜)([一二三四五六日天])""")
internal val clock = Regex("""(凌晨|早上|上午|中午|下午|傍晚|晚上|今晚|明晚|晚)?\s{0,4}(?<!\d)([01]?\d|2[0-3]|十二|十一|十|[一二两三四五六七八九])(?:[:：]([0-5]\d)|[点时](半|[0-5]?\d分?)?)(?!\d)""")
internal val place = Regex("""(?:地点|地址|教室|会场)\s*[:：为]\s*([^\n，。；,]{2,36})|(?:在|前往|去)([一-龥a-zA-Z0-9 -]{2,20}(?:楼|馆|厅|室|教|校区)[\da-zA-Z一二三四五六七八九 室]{0,10})""")
private val cancel = Regex("取消|延期另行|暂缓|暂停|已结束|结束了|回顾|纪要|圆满|无需参加|录播|回放")
private val question = Regex("""[？?]|吗$|几点交|有人知道|哪位有""")
private val instruction = Regex("请.{0,12}(提交|上交|交齐|填写|完成)")
private val revised = Regex("取消|延期|改期|暂停")
private val schoolTopic = Regex("课件|上课|通知|报名|查收|考试|讲义|签到")
private val sentences = Regex("[。！!，,；\\n]")
private val leading = Regex("""^(?:各位同学(?:们)?好?|同学们好|大家好|请大家|通知|转发|请各位同学|[，,。！!：:\s]){1,32}""")

// Require an actual instruction or announcement. A topic word, date, @all or a role in a
// nickname alone is not evidence, especially in casual groups.
internal val conversation = Regex(
    """^(?:我(?!校|院|系|部|班|们将|们定于|们将于|们于)|你(?!们好)|他|她|咱俩|本人|听说|据说|求问|有没有|有谁|谁能|谁有|谁去|能不能|好像|感觉|刚才我)|""" +
        """在哪[儿里]?|怎么(?:办|交|写|选|报名|去)|什么时[候间]|哪天|多少分|几号交|几点(?:开始|开会|考试)|咋办|写完了|写不完|没写完|不想去|哈哈|笑死|好难|[吗嘛呢呀吧啊哦啦哎][！!。~～]*$"""
)
// In a student question the teacher is the addressee, not the author. Read the whole
// notification, since QQ/WeChat often omit the last sentence or its question mark.
private val asksStaff = Regex(
    """请问|请教(?:一下|您|老师|助教)|想问|问一?下|想咨询|想确认|求问|求解答|打扰(?:了|一下|您)|""" +
        """(?:^|[\s，,。！!])@?[^\s，,。！!]{0,14}(?:老师|助教|教授|辅导员|学委)(?:您好|你好|好[，,\s]|[，,：:\s]+(?:我|咱|这|那|能|您|请|想|作业|实验|上次|今天|明天))|""" +
        """(?:老师|助教|教授)[，,：:\s]*(?:能否|可否|麻烦|请帮|我想|您看|请您)"""
)
private val queryWords = Regex(
    """什么时候|什么时间|什么要求|什么格式|什么方式|什么地方|什么平台|怎么|如何(?:交|提交|上传|填写|报名)|""" +
        """需不需要|要不要|可不可以|能不能|行不行|是不是|有没有|算不算|会不会|可否|能否|是否(?:要|需|可以|能)|""" +
        """几时|几点|哪[一天里个种节门]|有谁知道|谁知道|还要交|[吗嘛](?=[\s。！!，,、~～；;]|$)|[么][\s。！!，,~～]*$"""
)
private val directMention = Regex("""@[^\s，,。！!]{0,18}(?:老师|助教|教授|辅导员|学委)""")
internal fun studentQuestion(raw: String): Boolean {
    val text = raw.replace(atAll, "")
    if (asksStaff.containsMatchIn(text)) return true
    if (directMention.containsMatchIn(text) && !atAll.containsMatchIn(raw)) return true
    if (!queryWords.containsMatchIn(text)) return false
    // An official notice may contain instructions for asking questions or a FAQ link.
    return !(atAll.containsMatchIn(raw) && formal.containsMatchIn(raw) &&
        !text.contains('？') && !text.contains('?'))
}

internal val leisure = Regex("闲聊|水群|吹水|摸鱼|开黑|吃瓜|闲扯|游戏群|拼单|二手|交友")
private val academicGroup = Regex("课程群|教学群|班级群|班群|年级群|通知群|课代表|实验班|[0-9一二三四五六七八九十]班")
private val formal = Regex("【[^】]{1,24}(?:通知|安排|提醒|公告)】|特此通知|现将|请(?:各位|大家|全体|同学)|请.{0,10}查收|务必|定于|现已发布|已公布|现已开放|已上传|截止(?:日期|时间)|时间[:：]|地点[:：]")
private val academicChange = Regex("雨天课|座位安排|(?:考试|期末测试|课程|考场|教室|上课).{0,10}(?:安排|调整|变更|改为|更换|更新|发布|通知|公布|上传|开放)|(?:选课|补选|奖学金|报名).{0,10}(?:开始|开放|通知|截止|安排|申请|结束)|(?:停课|调课|补课|换教室)(?:通知|安排|一天|一周|一次)")
private val taskInstruction = Regex("请.{0,24}(?:交|填|完成|准备|预习|上传)|提交|截止|截至|上交|布置|发布|预习|填写|每组|下节课|交到|上传|前交|需交|发群|按时|务必")
internal val personalReply = Regex("我记得|好像|应该是|应该要|说的|没说|说过|刚说|不是说|好像是|好像要|听说|据说|我觉得|印象里|好像在|没听|不清楚|忘了|才知道|不确定|不知道|原来是|以为|有没有人")
private val eventInstruction = Regex("召开|举办|举行|准时|务必|定于|请.{0,12}(?:参加|出席|到场|参会)|主讲人|地点[:：]|会议时间|讲座时间")
private val shortMeeting = Regex("""^(?:今天|明天|后天|今晚|明晚|[本下这]?周[一二三四五六日天])?(?:上午|下午|晚上|中午)?\s*\d{1,2}(?:[:：]\d{2}|点半?)\s*(?:开会|开班会|组会|例会)[。!！]?$""")

private fun acceptChat(text: String, raw: String, group: String, sender: String, course: String,
                       candidate: String?, dated: Boolean, practice: Boolean, optional: Boolean): Boolean {
    val trusted = teacher.containsMatchIn(sender) || academicGroup.containsMatchIn(group) ||
        (course.isNotBlank() && (group.contains(course, true) || sender.contains(course, true)))
    val broadcast = atAll.containsMatchIn(raw)
    val announcement = formal.containsMatchIn(raw) ||
        (broadcast && "发布" in text && "申请" in text && "项目" in text)
    val dedicated = trusted || broadcast
    if ((conversation.containsMatchIn(text) || personalReply.containsMatchIn(text)) && !(announcement && (dedicated || text.length >= 45))) return false
    if (leisure.containsMatchIn(group) && !practice && !(announcement && (broadcast || trusted))) return false
    return when (candidate) {
        HOMEWORK -> taskInstruction.containsMatchIn(text) || (dedicated && (dated || action.containsMatchIn(text))) ||
            (announcement && assignment.containsMatchIn(text))
        MEETING, TALK -> practice || (dated && (dedicated || announcement || optional ||
            eventInstruction.containsMatchIn(text) || shortMeeting.matches(text))) ||
            requiredAttendance.containsMatchIn(text) || (dedicated && eventInstruction.containsMatchIn(text))
        OTHER -> dedicated && instruction.containsMatchIn(text)
        else -> academicChange.containsMatchIn(text) ||
            (bulletin.containsMatchIn(text) && (announcement || (dedicated && (dated || action.containsMatchIn(text))) ||
                (dated && revisedSchedule.containsMatchIn(text)))) ||
            (revised.containsMatchIn(text) && (lecture.containsMatchIn(text) || meeting.containsMatchIn(text))) ||
            (trusted && schoolTopic.containsMatchIn(text) && materialUpdate.containsMatchIn(text))
    }
}

private val revisedSchedule = Regex("停课|调课|补课|换教室|改到|调整|更换|变更|截止")
private val materialUpdate = Regex("更新|上传|发布|查收|开放|发放|下载|变更|调整|截止")

internal fun readDay(text: String, base: LocalDate): LocalDate? {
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

internal fun readClock(match: MatchResult, afternoon: Boolean = false): LocalTime {
    val (period, h, m, alt) = match.destructured
    var hour = h.toIntOrNull() ?: when (h) {
        "两" -> 2
        "十二" -> 12
        "十一" -> 11
        else -> "一二三四五六七八九十".indexOf(h) + 1
    }
    if (hour in 1..11 && (period in listOf("下午","傍晚","晚上","今晚","明晚","晚") ||
            (period.isBlank() && afternoon) || (period == "中午" && hour <= 2))) hour += 12
    if (hour == 12 && period == "凌晨") hour = 0
    return LocalTime.of(hour, m.toIntOrNull() ?: if (alt == "半") 30 else alt.removeSuffix("分").toIntOrNull() ?: 0)
}

private val document = Regex("""^(?:\[文件]|【文件】|附件|文件名|命名|格式|提交至|提交到|要求|补充|说明|注意事项|材料|链接|腾讯会议|会议链接|入会链接|作业链接|参会方式|请查收|请携带|请带|请看附件|详见|参见|参考资料|以上是|如图|\d+[.、]|[（(]\d+[)）])|\.(?:pdf|pptx?|docx?|xlsx?|zip)(?:$|\s)""", RegexOption.IGNORE_CASE)
private val standaloneRoom = Regex("""^(?:[一-龥A-Za-z]{1,10}(?:楼|馆|教|区|厅|室|座)|[A-Z])\s*[-A-Za-z]?\d{2,4}(?:室|教室)?[。！]?$""")
private val datePart = Regex("""^(?:今天|明天|明晚|今晚|后天|(?:下下|下|本|这)?(?:周|星期|礼拜)[一二三四五六日天]|(?:20\d\d[./年-])?\d{1,2}[月./-]\d{1,2}[日号]?)(?:[，,。 ]*(?:上午|下午|中午|晚上)?)?$""")
internal fun likelyDetail(text: String) = document.containsMatchIn(text) || standaloneRoom.matches(text) ||
    datePart.matches(text) || extraInfo.containsMatchIn(text) || simpleTime.containsMatchIn(text)

private val extraInfo = Regex(
    """^(?:补充(?:说明)?|时间|会议时间|讲座时间|作业要求|要求|地点|教室|地址|会场|会议号|提交(?:时间|方式|格式|地点|地址)|格式|截止|截至|请.{0,8}(?:提交|上交|上传|带好|准备|签到)|记得带|统一交|交到|在.{1,12}(?:楼|馆|室|教)|于.{0,18}前交|大家.{0,12}(?:要求|记得|务必))"""
)
private val newTopic = Regex("""^(?:另外|另一个|还有一|其次|第二项|另请|再布置|【|@全体|@所有人)|第[一二三四五六七八九十\d]+(?:次|项|份)作业""")
private val simpleTime = Regex("""^(?:今天|明天|明晚|今晚|后天|[下本这]?周[一二三四五六日天]|[0-9]{1,2}月[0-9]{1,2}日)?(?:上午|下午|晚上|中午)?\s*[0-9一二两三四五六七八九十]{1,2}(?:[:：]\d{2}|点半?)""")
private val commonWork = Regex("预习报告|实验报告|课程论文|课后作业|小组展示|小组作业")

// A labelled time or place arriving before the topic stays only in the short memory buffer.
private val lead = Regex("""^(?:会议时间|讲座时间|时间|地点|会议地点|会场|截止时间|教室)\s*[:：]""")
internal fun leadingDetail(text: String): Boolean =
    text.length <= 80 && (lead.containsMatchIn(text) || standaloneRoom.matches(text) || datePart.matches(text) ||
        simpleTime.matchEntire(text) != null) && !studentQuestion(text) && !question.containsMatchIn(text) &&
        !personalReply.containsMatchIn(text) && !sensitiveChat(text) && !hasRevision(text)

internal fun canStartChat(body: String): Boolean =
    (assignment.containsMatchIn(body) || meeting.containsMatchIn(body) || lecture.containsMatchIn(body) ||
        bulletin.containsMatchIn(body)) && !studentQuestion(body) && !sensitiveChat(body) &&
        !noise.containsMatchIn(body) && !question.containsMatchIn(body) && !personalReply.containsMatchIn(body)

private val detailLabel = Regex("""^【(时间|地点|教室|附件|补充|要求|提交方式|截止时间|文件|格式)】""")
internal fun canExtendChat(first: String, raw: String): Boolean {
    val next = raw.replace(atAll, "").trim().replace(detailLabel, "$1：")
    if (next.length > 1500 || newTopic.containsMatchIn(next) || separateWork.containsMatchIn(next) ||
        hasRevision(next) || studentQuestion(next) ||
        question.containsMatchIn(next) || noise.containsMatchIn(next) || conversation.containsMatchIn(next) ||
        personalReply.containsMatchIn(next) || sensitiveChat(next) || cancel.containsMatchIn(next)) return false
    if (meeting.containsMatchIn(next) && !meeting.containsMatchIn(first)) return false
    if (lecture.containsMatchIn(next) && !lecture.containsMatchIn(first)) return false
    if (assignment.containsMatchIn(next) && !assignment.containsMatchIn(first) &&
        !document.containsMatchIn(next)) return false
    if (taskNumberIn(next) != null && taskNumberIn(first) != null && taskNumberIn(next) != taskNumberIn(first)) return false
    val work = commonWork.find(next)?.value
    if (work != null && work !in first) return false
    if (work != null && "要求" in next) return true
    // A follow-up can be a full paragraph and mention the assignment again. A relative
    // hand-in instruction must stay with its original, even without a resolvable date.
    if (assignment.containsMatchIn(first) && assignment.containsMatchIn(next) &&
        taskNumberIn(next) != null && taskNumberIn(first) != taskNumberIn(next)) return false
    val sameWork = ("作业" in first && "作业" in next) || ("报告" in first && "报告" in next) || work != null
    if (sameWork && handInDetail.containsMatchIn(next) && !separateWork.containsMatchIn(next)) return true
    if (next.startsWith("提交") && !assignment.containsMatchIn(first)) return false
    return likelyDetail(next) ||
        (assignment.containsMatchIn(first) && next.length <= 60 &&
            (dayHint.containsMatchIn(next) || clock.containsMatchIn(next)) && dueHint.containsMatchIn(next))
}

private val handInDetail = Regex(
    "交.{0,8}时间|时间.{0,14}(?:交|之前|截止)|(?:作业|报告).{0,20}(?:之前|截止|交给|交到|提交方式)|" +
        "(?:之前|以前).{0,10}(?:交|发到|上传)|(?:截止|截至|收取|提交).{0,8}(?:时间|地点|方式|格式)"
)
private val separateWork = Regex("另[一有]|新(?:的)?作业|下(?:一)?次作业|下(?:一)?份报告|再布置|第二份|第二项|其他作业|另一门")
private val dayHint = Regex("今天|明天|后天|[本下这]?周[一二三四五六日天]|本周|下周")
private val dueHint = Regex("之前交|前提交|截止|交到|上传至")

// Chat is opt-in. A sender or a course match alone must never make a conversation eligible.
internal fun recognize(body: String, base: LocalDate, group: String = "", sender: String = "",
                       courses: List<String> = emptyList(), chat: Boolean = false): Recognition? {
    val raw = body.take(5000).replace(stripLink, "链接").lineSequence().joinToString("\n") { it.replace(detailLabel, "$1：") }.replace('\u2005',' ').trim()
    val text = raw.replace(atAll, "").replace(leading, "").trim()
    if (text.isEmpty() || (chat && (sensitiveChat(raw) || studentQuestion(raw)))) return null
    val course = courses.firstOrNull {
        it.length >= 2 && (group.contains(it,true) || text.contains(it,true) || sender.contains(it,true))
    }.orEmpty()
    val context = (if (course.isNotEmpty()) 2 else 0) + (if (teacher.containsMatchIn(sender)) 2 else 0) +
        (if (atAll.containsMatchIn(raw) || "同学" in raw) 1 else 0)
    val deadline = if (assignment.containsMatchIn(text)) deadlineText(text) else null
    val whenLine = deadline ?: timeLabel.find(text)?.groupValues?.get(1)
    val schedule = whenLine ?: text
    val day = readDay(schedule, base) ?: if (whenLine != null) readDay(text,base) else null
    val first = clock.find(schedule) ?: if (whenLine != null && deadline == null) clock.find(text) else null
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
    if (chat && (negative || !acceptChat(text, raw, group, sender, course, candidate, dated, practiceClass, optional)))
        return null

    val start = first?.let { readClock(it) }
    val end = if (first != null && start != null) {
        val rest = (if (clock.containsMatchIn(schedule)) schedule else text).substring(first.range.last + 1)
        clock.find(rest)?.takeIf { rest.take(it.range.first).trim() in setOf("-", "–", "—", "~", "～", "至", "到") }
            ?.let { readClock(it, start.hour >= 12) }?.takeIf { it > start }
    } else null
    val room = place.find(text)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }?.trim()
        ?: text.lineSequence().map { it.trim() }.firstOrNull { standaloneRoom.matches(it) }.orEmpty()
    val lines = text.split(sentences).map { it.trim() }.filter { it.length > 2 }
    val subject = when(kind) { TALK -> lecture; MEETING -> meeting; HOMEWORK -> assignment; else -> bulletin }
    val title = lines.firstOrNull { subject.containsMatchIn(it) } ?: lines.firstOrNull() ?: text
    val range = kind == TALK || kind == MEETING
    val at = if (kind == HOMEWORK && end != null) end else start
    return Recognition(kind, title.take(64), day?.toString(), at?.toString(), end?.takeIf { range }?.toString(), room, course)
}
