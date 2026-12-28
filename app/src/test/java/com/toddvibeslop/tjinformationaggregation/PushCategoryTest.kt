package com.toddvibeslop.tjinformationaggregation

import com.toddvibeslop.tjinformationaggregation.notices.pushCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class PushCategoryTest {
    @Test fun specificTypesTakePriorityOverGenericTitles() {
        assertEquals("考试", pushCategory("通知", "期末考试安排"))
        assertEquals("作业", pushCategory("课程消息", "请提交本周作业"))
        assertEquals("签到", pushCategory("签到提醒", "课堂通知"))
    }

    @Test fun unknownMessagesRemainVisible() {
        assertEquals("课程通知", pushCategory("新公告", "教室调整"))
        assertEquals("其他", pushCategory("消息", "附件"))
    }
}
