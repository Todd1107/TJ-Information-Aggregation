package com.toddvibeslop.tjinformationaggregation

import androidx.test.platform.app.InstrumentationRegistry
import com.toddvibeslop.tjinformationaggregation.notices.*
import com.toddvibeslop.tjinformationaggregation.school.data.TermCatalog
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class LocalBackupTest {
    @Test fun encryptedLocalRoundTripAndMerge() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val term = TermCatalog(app, id).active()
        val plan = planStore(app, id, term.id)
        try {
            val change = personal(term.firstMondayDate()).copy(title = "测试", tint = "Art")
            val task = Todo(title = "练习", done = true, leads = listOf(60, 120))
            plan.saveChanges(listOf(change))
            plan.saveTodos(listOf(task))
            val data = app.snapshot(id)
            data.validate()
            val key = UUID.randomUUID().toString().toCharArray()
            val clear = Json.encodeToString(data)
            assertFalse(clear.contains(id))
            val restored = Json.decodeFromString<Backup>(BackupCipher.open(BackupCipher.seal(clear.toByteArray(), key), key).decodeToString())
            assertEquals(data, restored)
            plan.saveTodos(emptyList())
            plan.saveChanges(listOf(change.copy(title = "本机编辑")))
            app.restore(id, restored, false)
            assertEquals("本机编辑", plan.changes().single().title)
            assertEquals(task, plan.todoEdits().single())
            app.restore(id, restored, true)
            assertEquals(change, plan.changes().single())
        } finally {
            plan.edit().clear().commit()
            app.deleteSharedPreferences("terms_$id")
        }
        Unit
    }
}
