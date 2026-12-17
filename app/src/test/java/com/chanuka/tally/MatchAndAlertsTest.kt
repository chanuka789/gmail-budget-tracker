package com.chanuka.tally

import com.chanuka.tally.data.backup.BackupCrypto
import com.chanuka.tally.data.export.XlsxWriter
import com.chanuka.tally.domain.Alerts
import com.chanuka.tally.domain.Category
import com.chanuka.tally.domain.Deposit
import com.chanuka.tally.domain.Match
import com.chanuka.tally.domain.Matcher
import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.Source
import com.chanuka.tally.domain.Subscription
import com.chanuka.tally.domain.parse.NotificationParser
import com.chanuka.tally.domain.parse.PaymentNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.util.zip.ZipInputStream

class MatchAndAlertsTest {
    private val day = LocalDate.of(2026, 12, 10)
    private fun note(amount: Double, at: LocalTime, merchant: String = "Uber", card: String? = "4821") =
        Purchase(1, merchant, Category.Transport, amount, day, at, listOf(Source.Notification), cardLast4 = card)
    private fun email(amount: Double, d: LocalDate, at: LocalTime, merchant: String = "Uber") =
        Purchase(2, merchant, Category.Transport, amount, d, at, listOf(Source.Email))

    @Test fun sameAmountSoonAfterIsSame() {
        assertEquals(Match.Same, Matcher.compare(note(23.5, LocalTime.of(20, 0)), email(23.5, day, LocalTime.of(20, 6))))
    }

    @Test fun lateEmailWithTipIsMaybe() {
        assertEquals(Match.Maybe, Matcher.compare(note(23.5, LocalTime.of(20, 0)), email(27.0, day.plusDays(1), LocalTime.of(9, 0))))
    }

    @Test fun afterThreeDaysIsDifferent() {
        assertEquals(Match.Different, Matcher.compare(note(23.5, LocalTime.of(20, 0)), email(23.5, day.plusDays(4), LocalTime.of(9, 0))))
    }

    @Test fun otherShopIsDifferent() {
        assertEquals(Match.Different, Matcher.compare(note(23.5, LocalTime.of(20, 0)), email(26.0, day, LocalTime.of(21, 0), "Talabat")))
    }

    @Test fun pairsSkipThoseYouKeptApart() {
        val n = note(23.5, LocalTime.of(20, 0)); val e = email(27.0, day, LocalTime.of(22, 0))
        assertEquals(1, Matcher.pairs(listOf(n, e)).size)
        assertTrue(Matcher.pairs(listOf(n, e), setOf(Matcher.pairKey(n, e))).isEmpty())
    }

    @Test fun readsWalletNotification() {
        val r = NotificationParser.parse(PaymentNote(NotificationParser.WALLET, "Talabat", "QAR 45.00 with Visa ••4821", 0))!!
        assertEquals("Talabat", r.merchant)
        assertEquals(45.0, r.amount, 0.001)
        assertEquals("4821", r.cardLast4)
    }

    @Test fun ignoresOtherAppsAndCodes() {
        assertNull(NotificationParser.parse(PaymentNote("com.whatsapp", "Mum", "QAR 45.00", 0)))
        assertNull(NotificationParser.parse(PaymentNote(NotificationParser.WALLET, "Card", "Your verification code is 1234 for QAR 5.00", 0)))
    }

    @Test fun budgetAlertsAt80And100() {
        val m = YearMonth.of(2026, 12)
        val p = listOf(Purchase(1, "Lulu", Category.Groceries, 500.0, LocalDate.of(2026, 12, 3)))
        val a = Alerts.budgets(p, mapOf(Category.Groceries to 600.0), m)
        assertEquals("budget:2026-12:Groceries:80", a.single().key)
        val b = Alerts.budgets(p, mapOf(Category.Groceries to 450.0), m)
        assertTrue(b.single().key.endsWith(":100"))
    }

    @Test fun renewalAndDepositReminders() {
        val s = Subscription("Netflix", Category.Subscriptions, 39.0, day.plusDays(2))
        assertEquals("Netflix renews in 2 days", Alerts.renewals(listOf(s), day).single().title)
        val d = Deposit(1, "CBQ", "QAR", 10_000.0, 4.0, day.minusYears(1), day.plusDays(5))
        assertEquals(1, Alerts.deposits(listOf(d), day).size)
        assertTrue(Alerts.deposits(listOf(d), day.minusDays(30)).isEmpty())
    }

    @Test fun backupOpensOnlyWithTheRightPhrase() {
        val sealed = BackupCrypto.seal("hello".toByteArray(), "correct horse")
        assertEquals("hello", String(BackupCrypto.open(sealed, "correct horse")))
        assertTrue(runCatching { BackupCrypto.open(sealed, "wrong phrase") }.isFailure)
    }

    @Test fun excelFileHasBothSheets() {
        val bytes = XlsxWriter.tallyExport(listOf(Purchase(1, "Lulu & Co <x>", Category.Groceries, 12.5, day)))
        val names = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z -> while (true) { names += (z.nextEntry ?: break).name } }
        assertTrue("xl/worksheets/sheet2.xml" in names && "[Content_Types].xml" in names)
        assertEquals("AA", XlsxWriter.col(26))
    }
}
