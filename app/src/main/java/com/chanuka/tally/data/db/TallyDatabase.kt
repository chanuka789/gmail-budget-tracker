package com.chanuka.tally.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/** One purchase as saved on the phone. */
@Entity(tableName = "purchases", indices = [Index(value = ["sourceKey"], unique = true), Index("epochDay")])
data class PurchaseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Gmail message id (or notification key), so the same email is never read twice. */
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
)

@Dao
interface PurchaseDao {
    @Query("SELECT * FROM purchases ORDER BY epochDay DESC, minuteOfDay DESC")
    fun observeAll(): Flow<List<PurchaseEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<PurchaseEntity>): List<Long>

    @Query("SELECT COUNT(*) FROM purchases")
    suspend fun count(): Int
}

@Database(entities = [PurchaseEntity::class], version = 1, exportSchema = false)
abstract class TallyDatabase : RoomDatabase() {
    abstract fun purchases(): PurchaseDao

    companion object {
        @Volatile private var instance: TallyDatabase? = null
        fun get(context: Context): TallyDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, TallyDatabase::class.java, "tally.db").build().also { instance = it }
        }
    }
}
