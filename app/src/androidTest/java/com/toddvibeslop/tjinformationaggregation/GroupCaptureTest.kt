package com.toddvibeslop.tjinformationaggregation

import android.app.Notification
import android.app.Person
import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.toddvibeslop.tjinformationaggregation.notices.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class GroupCaptureTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val groups = listOf(CaptureGroup(PushSource.QQ, "Test Group"))
    private fun plain(name: String) = Notification.Builder(context, "test")
        .setContentTitle(name).setContentText("  [test] text\n原文  ").build()

    @Test fun exactPackageAndTitleOnly() {
        fun read(n: Notification, source: PushSource = PushSource.QQ) = captureNotice(source, n, 1, 42, groups)
        assertNotNull(read(plain("Test Group")))
        for (name in listOf("Test Group ", "test group", "My Test Group", "Test Group(2条)", "Test", "Test  Group"))
            assertNull(read(plain(name)))
        assertNull(read(plain("Test Group"), PushSource.WeChat))
        assertNull(read(plain("Test Group"), PushSource.Learning))
        val n = plain("Test Group")
        n.flags = n.flags or Notification.FLAG_GROUP_SUMMARY
        assertNull(read(n))
        val direct = plain("Test Group")
        direct.extras.putBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        assertNull(read(direct))
    }

    @Test fun conversationTakesPriorityAndPreservesVisibleText() {
        val sender = Person.Builder().setName("Test Sender").build()
        val n = Notification.Builder(context, "test")
            .setStyle(Notification.MessagingStyle(Person.Builder().setName("Test User").build())
                .setConversationTitle("Test Group").setGroupConversation(true)
                .addMessage("  one\ntwo  ", 1234, sender)).build()
        val result = requireNotNull(captureNotice(PushSource.QQ, n, 1235, 5, groups))
        assertEquals(ChatLine(1234,"Test Sender","  one\ntwo  "), result.messages.single())
        n.extras.putCharSequence(Notification.EXTRA_CONVERSATION_TITLE, "Other")
        n.extras.putCharSequence(Notification.EXTRA_TITLE, "Test Group")
        assertNull(captureNotice(PushSource.QQ, n, 1236, 5, groups))
    }

    @Test fun encryptedLocalRoundTripStopsAndClears() = runBlocking {
        val folder = "capture_test_" + UUID.randomUUID()
        val dir = File(context.noBackupFilesDir, folder)
        val vault = GroupCapture(context, folder)
        try {
            vault.configure(groups)
            assertFalse(vault.state.value.enabled)
            val n = plain("Test Group")
            vault.capture(PushSource.QQ, n, 1235, 9, 0)
            vault.enable(true)
            val start = vault.startedAt
            vault.capture(PushSource.QQ, n, start - 1, 9, start)
            vault.capture(PushSource.WeChat, n, start, 9, start)
            assertEquals(0, vault.state.value.count)
            repeat(2) { vault.capture(PushSource.QQ, n, start, 9, start) }
            assertEquals(1, vault.state.value.count)
            for (file in dir.listFiles().orEmpty()) {
                val bytes = file.readBytes().decodeToString()
                assertFalse(bytes.contains("Test Group"))
                assertFalse(bytes.contains("[test] text"))
            }
            val restored = GroupCapture(context, folder)
            assertEquals(groups, restored.load().groups)
            assertEquals(1, restored.state.value.count)
            restored.enable(false)
            restored.capture(PushSource.QQ, n, start + 1, 10, start)
            val download = restored.export()
            try {
                assertEquals("media", download.uri.authority)
                val json = requireNotNull(context.contentResolver.openInputStream(download.uri))
                    .bufferedReader().use { it.readText() }
                val row = Json.decodeFromString<List<RawGroupNotice>>(json).single()
                assertEquals("  [test] text\n原文  ", row.text)
                assertEquals(start, row.postedAt)
            } finally {
                context.contentResolver.delete(download.uri, null, null)
            }
            restored.clear()
            assertEquals(0, GroupCapture(context, folder).load().count)
        } finally {
            vault.clear()
            com.toddvibeslop.tjinformationaggregation.notices.data.EncryptedFileStore(
                context, "$folder/groups", "juji_${folder}_config").clear()
            context.deleteSharedPreferences(folder)
            dir.delete()
        }
        Unit
    }
}
