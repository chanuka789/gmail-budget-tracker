package com.chanuka.tally.data.db

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** One purchase (or cash withdrawal) as saved on the phone. */
@kotlinx.serialization.Serializable
@Entity(tableName = "purchases", indices = [Index(value = ["sourceKey"], unique = true), Index("epochDay")])
data class PurchaseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Gmail message id, notification key or "manual:…", so the same message is never read twice. */
    val sourceKey: String,
    val merchant: String,
    val category: String,
    val amount: Double,
    val currency: String,
    val amountQar: Double,
    val epochDay: Long,
    val minuteOfDay: Int,
    val sources: String,
    val sender: String,
    val summary: String,
    val cardLast4: String?,
    val isWithdrawal: Boolean,
    val needsCheck: Boolean,
    /** Account the money came from: a bank account, or the cash wallet for cash spends. */
    val accountId: Long? = null,
    /** Website of the merchant, for its logo. */
    val domain: String? = null,
    val note: String? = null,
    /** Emails and notifications joined into this purchase, e.g. "gmail:abc,notif:123". */
    val linkedKeys: String? = null,
    /** "spend" for money spent, "in" for money received (salary, a transfer arriving), "out" for money sent to your own account. */
    @ColumnInfo(defaultValue = "spend") val kind: String = "spend",
    /** True when it belongs to the company side rather than your personal money. */
    @ColumnInfo(defaultValue = "0") val company: Boolean = false,
    /** Both halves of a transfer to yourself share this number (the id of the sending row). */
    val transferId: Long? = null,
    /** The salary or income in Accounts that this received money is, so it isn't counted twice. */
    val incomeId: Long? = null,
    /** The email address it came from, for "Never count emails like this". */
    val fromAddress: String? = null,
    /** The available balance the bank's email gave after this payment. */
    val balanceAfter: Double? = null,
    /** Why Tally wants you to look at this payment, in plain words. */
    val checkReason: String? = null,
)

/**
 * A payment taken out of your totals, kept so it can come back in one tap and so its email is never read again:
 * one joined into another ("merged"), one you deleted ("deleted"), or one a "Never count" rule removed ("blocked").
 */
@kotlinx.serialization.Serializable
@Entity(tableName = "set_aside", indices = [Index("sourceKey")])
data class SetAsideEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val reason: String,
    /** The payment it was joined into, for merged ones. */
    val keptId: Long?,
    val sourceKey: String,
    /** The whole payment as it was, to put it back. */
    val json: String,
    val atMillis: Long,
    /** Why Tally joined it, in plain words. */
    val why: String = "",
    /** The "Never count" rule that removed it. */
    val ruleId: Long? = null,
)

/** "Never count emails like this": emails from this sender with this kind of subject are never read as payments. */
@kotlinx.serialization.Serializable
@Entity(tableName = "email_blocks")
data class EmailBlockEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The sender's name as Tally shows it. */
    val sender: String,
    /** The sender's email address, when known. */
    val fromAddress: String?,
    /** The subject with its numbers and dates taken out. */
    val subjectShape: String,
    /** A subject it came from, to show in Settings. */
    val example: String,
    val createdMillis: Long,
)

/**
 * What Tally learned from one of your edits, for one shop or sender. Each field is used on new payments from there;
 * a field left empty was never taught.
 */
@kotlinx.serialization.Serializable
@Entity(tableName = "lessons")
data class LessonEntity(
    @PrimaryKey val key: String,
    /** The shop's name as you first saw it, to show in Settings. */
    val seenAs: String,
    val merchant: String? = null,
    val category: String? = null,
    val company: Boolean? = null,
    val accountId: Long? = null,
    val note: String? = null,
    /** A split as parts of the total: "Groceries|0.7|0;Shopping|0.3|0" (category, share, company). */
    val split: String? = null,
    /** The total the split was taught on; a new payment far from it is left for you to check instead. */
    val splitTotal: Double? = null,
    val updatedMillis: Long = 0,
    val uses: Int = 0,
)

/** What the user taught Tally: this merchant always goes in this category. */
@kotlinx.serialization.Serializable
@Entity(tableName = "merchant_rules")
data class MerchantRuleEntity(@PrimaryKey val merchantKey: String, val category: String, val domain: String? = null)

@kotlinx.serialization.Serializable
@Entity(tableName = "budgets")
data class BudgetEntity(@PrimaryKey val category: String, val monthlyLimit: Double)

/** A bank account or the cash wallet. Balances are typed in by the user; Tally never connects to a bank. */
@kotlinx.serialization.Serializable
@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** "Bank" or "Cash". */
    val kind: String,
    val currency: String,
    val openingBalance: Double,
    val openingEpochDay: Long,
    val cardLast4: String? = null,
    @ColumnInfo(defaultValue = "0") val company: Boolean = false,
    /** The main account for its money (see Account.primary). */
    @ColumnInfo(defaultValue = "0") val primaryAccount: Boolean = false,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "deposits")
data class DepositEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bank: String,
    val currency: String,
    val principal: Double,
    val ratePercent: Double,
    val startEpochDay: Long,
    val maturityEpochDay: Long,
    /** "AtMaturity", "Monthly" or "Compound". */
    val interestType: String,
    /** The account the money came out of, or null when no balance should drop (an older deposit). */
    val fromAccountId: Long? = null,
)

/** Salary or other income that lands every month. */
@kotlinx.serialization.Serializable
@Entity(tableName = "incomes")
data class IncomeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val amount: Double,
    val currency: String,
    val payDay: Int,
    val accountId: Long?,
    val startEpochDay: Long,
    val repeatsMonthly: Boolean,
    @ColumnInfo(defaultValue = "0") val company: Boolean = false,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val domain: String?,
    val category: String,
    val amount: Double,
    val currency: String,
    /** "Weekly", "Monthly" or "Yearly". */
    val cycle: String,
    val nextRenewalEpochDay: Long,
    val active: Boolean = true,
    val autoDetected: Boolean = false,
    @ColumnInfo(defaultValue = "0") val company: Boolean = false,
)

/** A bill you pay yourself (rent, electricity, a loan): Tally reminds you before it's due. */
@kotlinx.serialization.Serializable
@Entity(tableName = "bills")
data class BillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val amount: Double,
    val currency: String,
    /** The next day it's due. */
    val dueEpochDay: Long,
    /** "Monthly", "Yearly" or "Once". */
    val repeat: String,
    /** How many days before the due day the reminder comes. */
    val remindDaysBefore: Int,
    @ColumnInfo(defaultValue = "0") val company: Boolean = false,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "rates")
data class RateEntity(@PrimaryKey val code: String, val toQar: Double, val updatedMillis: Long, val manual: Boolean = false)

@kotlinx.serialization.Serializable
@Entity(tableName = "summaries")
data class SummaryEntity(@PrimaryKey val monthKey: String, val text: String, val createdMillis: Long)

@Dao
interface PurchaseDao {
    @Query("SELECT * FROM purchases ORDER BY epochDay DESC, minuteOfDay DESC")
    fun observeAll(): Flow<List<PurchaseEntity>>

    @Query("SELECT * FROM purchases ORDER BY epochDay DESC, minuteOfDay DESC")
    suspend fun all(): List<PurchaseEntity>

    @Query("SELECT * FROM purchases WHERE epochDay BETWEEN :from AND :to")
    suspend fun between(from: Long, to: Long): List<PurchaseEntity>

    @Query("SELECT * FROM purchases WHERE id = :id")
    suspend fun byId(id: Long): PurchaseEntity?

    @Query("SELECT * FROM purchases WHERE needsCheck = 1")
    suspend fun unsure(): List<PurchaseEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<PurchaseEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: PurchaseEntity): Long

    @Update suspend fun update(item: PurchaseEntity)

    @Delete suspend fun delete(item: PurchaseEntity)

    @Query("UPDATE purchases SET category = :category WHERE LOWER(merchant) = LOWER(:merchant)")
    suspend fun recategorize(merchant: String, category: String): Int

    /** A removed category's payments move to another one. */
    @Query("UPDATE purchases SET category = :to WHERE category = :from")
    suspend fun moveCategory(from: String, to: String): Int

    @Query("SELECT COUNT(*) FROM purchases")
    suspend fun count(): Int

    /** True when this email is already a purchase, or was joined into one. */
    @Query("SELECT (SELECT COUNT(*) FROM purchases WHERE sourceKey = :key OR (',' || linkedKeys || ',') LIKE '%,' || :key || ',%') + (SELECT COUNT(*) FROM set_aside WHERE sourceKey = :key) > 0")
    suspend fun isKnown(key: String): Boolean

    @Insert suspend fun setAside(e: SetAsideEntity): Long
    @Query("SELECT * FROM set_aside ORDER BY atMillis DESC") fun observeSetAside(): Flow<List<SetAsideEntity>>
    @Query("SELECT * FROM set_aside WHERE id = :id") suspend fun setAsideById(id: Long): SetAsideEntity?
    @Query("SELECT * FROM set_aside WHERE ruleId = :ruleId") suspend fun setAsideByRule(ruleId: Long): List<SetAsideEntity>
    @Delete suspend fun unsetAside(e: SetAsideEntity)
    @Query("DELETE FROM set_aside WHERE reason = 'merged' AND atMillis < :before") suspend fun forgetOldMerges(before: Long)

    @Query("SELECT * FROM email_blocks ORDER BY createdMillis DESC") fun observeBlocks(): Flow<List<EmailBlockEntity>>
    @Query("SELECT * FROM email_blocks") suspend fun blocks(): List<EmailBlockEntity>
    @Query("SELECT * FROM set_aside") suspend fun allSetAside(): List<SetAsideEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putSetAside(l: List<SetAsideEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putBlocks(l: List<EmailBlockEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putLessons(l: List<LessonEntity>)
    @Insert suspend fun addBlock(b: EmailBlockEntity): Long
    @Delete suspend fun removeBlock(b: EmailBlockEntity)
    @Query("SELECT * FROM lessons ORDER BY updatedMillis DESC") fun observeLessons(): Flow<List<LessonEntity>>
    @Query("SELECT * FROM lessons") suspend fun lessons(): List<LessonEntity>
    @Query("SELECT * FROM lessons WHERE `key` = :key") suspend fun lesson(key: String): LessonEntity?
    @Upsert suspend fun saveLesson(l: LessonEntity)
    @Query("DELETE FROM lessons WHERE `key` = :key") suspend fun forgetLesson(key: String)
    @Query("DELETE FROM purchases WHERE sourceKey LIKE :prefix || '%'") suspend fun deleteParts(prefix: String)
    @Query("SELECT * FROM set_aside WHERE keptId = :id AND reason = :reason ORDER BY atMillis DESC LIMIT 1") suspend fun snapshotOf(id: Long, reason: String): SetAsideEntity?

    @Query("DELETE FROM purchases")
    suspend fun clear()

    @Query("UPDATE purchases SET company = :company WHERE id = :id")
    suspend fun setCompany(id: Long, company: Boolean)

    @Query("UPDATE purchases SET note = :note WHERE id = :id")
    suspend fun setNote(id: Long, note: String?)

    @Query("UPDATE purchases SET company = :company WHERE LOWER(merchant) = LOWER(:merchant) AND kind = 'spend'")
    suspend fun setCompanyForMerchant(merchant: String, company: Boolean): Int

    @Query("UPDATE purchases SET company = :company WHERE accountId = :accountId")
    suspend fun setCompanyForAccount(accountId: Long, company: Boolean)

    @Query("SELECT * FROM purchases WHERE kind != 'spend' ORDER BY epochDay DESC")
    suspend fun moves(): List<PurchaseEntity>
}

@Dao
interface MoneyDao {
    @Query("SELECT * FROM merchant_rules") suspend fun rules(): List<MerchantRuleEntity>
    @Upsert suspend fun saveRule(rule: MerchantRuleEntity)

    @Query("SELECT * FROM budgets") fun observeBudgets(): Flow<List<BudgetEntity>>
    @Upsert suspend fun saveBudget(b: BudgetEntity)
    @Query("DELETE FROM budgets WHERE category = :category") suspend fun deleteBudget(category: String)
    @Query("UPDATE subscriptions SET category = :to WHERE category = :from") suspend fun moveSubscriptions(from: String, to: String)
    @Query("DELETE FROM merchant_rules WHERE category = :category") suspend fun deleteRulesFor(category: String)

    @Query("SELECT * FROM accounts ORDER BY kind DESC, id") fun observeAccounts(): Flow<List<AccountEntity>>
    @Query("SELECT * FROM accounts") suspend fun accounts(): List<AccountEntity>
    @Upsert suspend fun saveAccount(a: AccountEntity): Long
    @Delete suspend fun deleteAccount(a: AccountEntity)

    @Query("SELECT * FROM deposits ORDER BY maturityEpochDay") fun observeDeposits(): Flow<List<DepositEntity>>
    @Query("SELECT * FROM deposits") suspend fun deposits(): List<DepositEntity>
    @Upsert suspend fun saveDeposit(d: DepositEntity): Long
    @Delete suspend fun deleteDeposit(d: DepositEntity)

    @Query("SELECT * FROM incomes") fun observeIncomes(): Flow<List<IncomeEntity>>
    @Upsert suspend fun saveIncome(i: IncomeEntity): Long
    @Delete suspend fun deleteIncome(i: IncomeEntity)

    @Query("SELECT * FROM subscriptions ORDER BY active DESC, nextRenewalEpochDay") fun observeSubscriptions(): Flow<List<SubscriptionEntity>>
    @Query("SELECT * FROM subscriptions") suspend fun subscriptions(): List<SubscriptionEntity>
    @Upsert suspend fun saveSubscription(s: SubscriptionEntity): Long
    @Delete suspend fun deleteSubscription(s: SubscriptionEntity)

    @Query("SELECT * FROM rates") fun observeRates(): Flow<List<RateEntity>>
    @Query("SELECT * FROM rates") suspend fun rates(): List<RateEntity>
    @Upsert suspend fun saveRates(r: List<RateEntity>)

    @Query("SELECT * FROM summaries WHERE monthKey = :key") fun observeSummary(key: String): Flow<SummaryEntity?>
    @Query("SELECT * FROM merchant_rules") suspend fun allRules(): List<MerchantRuleEntity>
    @Query("SELECT * FROM budgets") suspend fun budgets(): List<BudgetEntity>
    @Query("SELECT * FROM incomes") suspend fun incomes(): List<IncomeEntity>
    @Query("SELECT * FROM summaries") suspend fun summaries(): List<SummaryEntity>
    @Insert suspend fun putPurchases(l: List<PurchaseEntity>)
    @Insert suspend fun putRules(l: List<MerchantRuleEntity>)
    @Insert suspend fun putBudgets(l: List<BudgetEntity>)
    @Insert suspend fun putAccounts(l: List<AccountEntity>)
    @Insert suspend fun putDeposits(l: List<DepositEntity>)
    @Insert suspend fun putIncomes(l: List<IncomeEntity>)
    @Insert suspend fun putSubscriptions(l: List<SubscriptionEntity>)
    @Insert suspend fun putSummaries(l: List<SummaryEntity>)
    @Query("SELECT * FROM bills ORDER BY dueEpochDay") fun observeBills(): Flow<List<BillEntity>>
    @Query("SELECT * FROM bills") suspend fun bills(): List<BillEntity>
    @Upsert suspend fun saveBill(b: BillEntity): Long
    @Delete suspend fun deleteBill(b: BillEntity)
    @Insert suspend fun putBills(l: List<BillEntity>)
    @Query("SELECT * FROM summaries WHERE monthKey = :key") suspend fun summaryOf(key: String): SummaryEntity?
    @Upsert suspend fun saveSummary(s: SummaryEntity)
}

@Database(
    entities = [
        PurchaseEntity::class, MerchantRuleEntity::class, BudgetEntity::class, AccountEntity::class,
        DepositEntity::class, IncomeEntity::class, SubscriptionEntity::class, RateEntity::class, SummaryEntity::class,
        BillEntity::class, SetAsideEntity::class, EmailBlockEntity::class, LessonEntity::class,
    ],
    version = 8,
    exportSchema = false,
)
abstract class TallyDatabase : RoomDatabase() {
    abstract fun purchases(): PurchaseDao
    abstract fun money(): MoneyDao

    companion object {
        /** Adds the money tables and the new purchase columns, keeping every saved purchase. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("accountId INTEGER", "domain TEXT", "note TEXT", "linkedKeys TEXT").forEach {
                    db.execSQL("ALTER TABLE `purchases` ADD COLUMN $it")
                }
                db.execSQL("CREATE TABLE IF NOT EXISTS `merchant_rules` (`merchantKey` TEXT NOT NULL, `category` TEXT NOT NULL, `domain` TEXT, PRIMARY KEY(`merchantKey`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `budgets` (`category` TEXT NOT NULL, `monthlyLimit` REAL NOT NULL, PRIMARY KEY(`category`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `accounts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `kind` TEXT NOT NULL, `currency` TEXT NOT NULL, `openingBalance` REAL NOT NULL, `openingEpochDay` INTEGER NOT NULL, `cardLast4` TEXT)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `deposits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `bank` TEXT NOT NULL, `currency` TEXT NOT NULL, `principal` REAL NOT NULL, `ratePercent` REAL NOT NULL, `startEpochDay` INTEGER NOT NULL, `maturityEpochDay` INTEGER NOT NULL, `interestType` TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `incomes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `payDay` INTEGER NOT NULL, `accountId` INTEGER, `startEpochDay` INTEGER NOT NULL, `repeatsMonthly` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `subscriptions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `domain` TEXT, `category` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `cycle` TEXT NOT NULL, `nextRenewalEpochDay` INTEGER NOT NULL, `active` INTEGER NOT NULL, `autoDetected` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `rates` (`code` TEXT NOT NULL, `toQar` REAL NOT NULL, `updatedMillis` INTEGER NOT NULL, `manual` INTEGER NOT NULL, PRIMARY KEY(`code`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `summaries` (`monthKey` TEXT NOT NULL, `text` TEXT NOT NULL, `createdMillis` INTEGER NOT NULL, PRIMARY KEY(`monthKey`))")
            }
        }

        /** Adds personal and company, money received and transfers, and bills. Every saved row stays as it was (personal, spent). */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `purchases` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'spend'")
                db.execSQL("ALTER TABLE `purchases` ADD COLUMN `company` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `purchases` ADD COLUMN `transferId` INTEGER")
                db.execSQL("ALTER TABLE `purchases` ADD COLUMN `incomeId` INTEGER")
                db.execSQL("ALTER TABLE `accounts` ADD COLUMN `company` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `incomes` ADD COLUMN `company` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `subscriptions` ADD COLUMN `company` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS `bills` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `dueEpochDay` INTEGER NOT NULL, `repeat` TEXT NOT NULL, `remindDaysBefore` INTEGER NOT NULL, `company` INTEGER NOT NULL DEFAULT 0)")
            }
        }

        /** Adds the sender's address to payments, and the places for set-aside payments and "Never count" rules. Nothing saved changes. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `purchases` ADD COLUMN `fromAddress` TEXT")
                db.execSQL("ALTER TABLE `purchases` ADD COLUMN `checkReason` TEXT")
                db.execSQL("ALTER TABLE `purchases` ADD COLUMN `balanceAfter` REAL")
                db.execSQL("ALTER TABLE `accounts` ADD COLUMN `primaryAccount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS `set_aside` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `reason` TEXT NOT NULL, `keptId` INTEGER, `sourceKey` TEXT NOT NULL, `json` TEXT NOT NULL, `atMillis` INTEGER NOT NULL, `why` TEXT NOT NULL, `ruleId` INTEGER)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_set_aside_sourceKey` ON `set_aside` (`sourceKey`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `email_blocks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sender` TEXT NOT NULL, `fromAddress` TEXT, `subjectShape` TEXT NOT NULL, `example` TEXT NOT NULL, `createdMillis` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `lessons` (`key` TEXT NOT NULL, `seenAs` TEXT NOT NULL, `merchant` TEXT, `category` TEXT, `company` INTEGER, `accountId` INTEGER, `note` TEXT, `split` TEXT, `splitTotal` REAL, `updatedMillis` INTEGER NOT NULL, `uses` INTEGER NOT NULL, PRIMARY KEY(`key`))")
            }
        }

        /** Fixed deposits remember the account their money came from. Saved deposits take nothing off any balance. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `deposits` ADD COLUMN `fromAccountId` INTEGER")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) = mergeFood(db)
        }

        fun mergeFood(db: SupportSQLiteDatabase) {
            for (table in listOf("purchases", "merchant_rules", "subscriptions", "lessons")) {
                db.execSQL("UPDATE $table SET category = 'Food' WHERE category = 'Groceries'")
            }
            db.execSQL("UPDATE lessons SET split = replace(split, 'Groceries|', 'Food|') WHERE split LIKE '%Groceries|%'")
            for (prefix in listOf("", "c:")) {
                db.execSQL("""INSERT OR REPLACE INTO budgets(category, monthlyLimit)
                    SELECT '${prefix}Food', SUM(monthlyLimit) FROM budgets
                    WHERE category IN ('${prefix}Food', '${prefix}Groceries') GROUP BY 'merged'""")
                db.execSQL("DELETE FROM budgets WHERE category = '${prefix}Groceries'")
            }
        }

        // Version 8 restores the version 6 schema. Only 1.9.0 and 1.9.1 used version 7.
        private val MIGRATION_6_8 = object : Migration(6, 8) {
            override fun migrate(db: SupportSQLiteDatabase) = Unit
        }

        // Rebuild for older Android SQLite versions without DROP COLUMN support.
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE purchases RENAME TO purchases_v7")
                db.execSQL("CREATE TABLE IF NOT EXISTS purchases (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sourceKey TEXT NOT NULL, merchant TEXT NOT NULL, category TEXT NOT NULL, amount REAL NOT NULL, currency TEXT NOT NULL, amountQar REAL NOT NULL, epochDay INTEGER NOT NULL, minuteOfDay INTEGER NOT NULL, sources TEXT NOT NULL, sender TEXT NOT NULL, summary TEXT NOT NULL, cardLast4 TEXT, isWithdrawal INTEGER NOT NULL, needsCheck INTEGER NOT NULL, accountId INTEGER, domain TEXT, note TEXT, linkedKeys TEXT, kind TEXT NOT NULL DEFAULT 'spend', company INTEGER NOT NULL DEFAULT 0, transferId INTEGER, incomeId INTEGER, fromAddress TEXT, balanceAfter REAL, checkReason TEXT)")
                db.execSQL("INSERT INTO purchases (id, sourceKey, merchant, category, amount, currency, amountQar, epochDay, minuteOfDay, sources, sender, summary, cardLast4, isWithdrawal, needsCheck, accountId, domain, note, linkedKeys, kind, company, transferId, incomeId, fromAddress, balanceAfter, checkReason) SELECT id, sourceKey, merchant, category, amount, currency, amountQar, epochDay, minuteOfDay, sources, sender, summary, cardLast4, isWithdrawal, needsCheck, accountId, domain, note, linkedKeys, kind, company, transferId, incomeId, fromAddress, balanceAfter, checkReason FROM purchases_v7")
                db.execSQL("UPDATE sqlite_sequence SET seq = MAX(seq, COALESCE((SELECT seq FROM sqlite_sequence WHERE name='purchases_v7'), 0)) WHERE name='purchases'")
                db.execSQL("DROP TABLE purchases_v7")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_purchases_sourceKey ON purchases (sourceKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_purchases_epochDay ON purchases (epochDay)")
            }
        }

        @Volatile private var instance: TallyDatabase? = null
        fun get(context: Context): TallyDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, TallyDatabase::class.java, "tally.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_8, MIGRATION_7_8)
                .build().also { instance = it }
        }
    }
}
