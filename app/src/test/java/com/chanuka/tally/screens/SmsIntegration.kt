package com.chanuka.tally.screens

import com.chanuka.tally.data.TallyRepository
import com.chanuka.tally.data.db.TallyDatabase
import com.chanuka.tally.data.toDomain
import com.chanuka.tally.domain.*
import com.chanuka.tally.work.ImportMode
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SmsIntegration {
    @Test fun sourceSwitchAndStorage() {
        val app = RuntimeEnvironment.getApplication()
        val repo = TallyRepository.get(app)
        val cfg = repo.imports
        assertTrue(cfg.email)
        shadowOf(app).grantPermissions(android.Manifest.permission.RECEIVE_SMS)
        cfg.update(ImportMode.SMS, setOf("CBQ"))
        val session = cfg.generation
        assertFalse(cfg.email)
        assertFalse(cfg.accepts("CBQ2", session))
        assertTrue(cfg.accepts("CBQ", session))
        val text = SmsPolicy.safeBody("Card 1234 used for QAR 10.50 at Store")!!
        val result = SmsPolicy.validate(text, """{"merchant":"Store","confirmed":true,"is_receipt":true,"direction":"spent","amount":10.50,"currency":"QAR","category":"Food"}""")!!
        runBlocking(Dispatchers.IO) {
            suspend fun save(key: String) = repo.saveSms(key,"CBQ",text,System.currentTimeMillis(),result,session)
            assertTrue(save("sms:one"))
            assertFalse(save("sms:one"))
            val row = TallyDatabase.get(app).purchases().all().single().toDomain()
            assertTrue(row.smsEvidence!!.contains(text))
            assertEquals(listOf(Source.SMS),row.sources)
            assertEquals(10.5,row.amount,0.001)
            repo.selectImport(ImportMode.Off)
            assertFalse(save("sms:two"))
            cfg.update(ImportMode.SMS)
            assertFalse(cfg.accepts("CBQ", session))
            cfg.update(ImportMode.SMS, emptySet())
            assertEquals(ImportMode.Off, cfg.mode.value)
        }
    }
}
