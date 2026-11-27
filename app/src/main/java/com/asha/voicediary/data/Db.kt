package com.asha.voicediary.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** kind: PREG (pregnant), MOTHER (delivered), NEWBORN (0-42 days), CHILD (vaccination age). */
@Entity
data class Patient(
    @PrimaryKey val id: Long,
    val name: String,
    val family: String,
    val kind: String,
    val lmpDay: Long? = null,   // epochDay of last menstrual period (pregnancy)
    val birthDay: Long? = null, // epochDay of birth (newborn/child) or delivery (mother)
) {
    val fullName get() = if (kind == "NEWBORN" || kind == "CHILD") "$name ($family)" else name
}

/**
 * The single source of truth. Every register, the due list and the incentive claim are views of this.
 * status: PENDING (voice note waiting for internet / confirmation), SAVED (confirmed by voice).
 * type: pregnancy_check, after_delivery, newborn, vaccination, other.
 */
@Entity
data class Visit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val patientId: Long? = null,
    val day: Long = LocalDate.now().toEpochDay(),
    val createdAt: Long = System.currentTimeMillis(),
    val status: String = "PENDING",
    val transcript: String = "",
    val audioPath: String? = null,
    val type: String = "other",
    val pregMonth: Int? = null,
    val bpSys: Int? = null,
    val bpDia: Int? = null,
    val weightKg: Double? = null,
    val hb: Double? = null,
    val symptoms: List<String> = emptyList(),
    val medsGiven: List<String> = emptyList(),
    val medsMissing: List<String> = emptyList(),
    val vaccines: List<String> = emptyList(),
    val nextVisitDay: Long? = null,
    val danger: List<String> = emptyList(),
    val flags: List<String> = emptyList(), // fields still missing or uncertain after questions
)

/** Editable incentive rate per visit type (rupees). Demo values, not official rates. */
@Entity
data class Rate(@PrimaryKey val type: String, val label: String, val rupees: Int)

class Converters {
    @TypeConverter fun fromList(l: List<String>) = l.joinToString("\u001F")
    @TypeConverter fun toList(s: String) = if (s.isEmpty()) emptyList() else s.split("\u001F")
}

@Dao
interface AppDao {
    @Query("SELECT * FROM Patient ORDER BY id") fun patients(): Flow<List<Patient>>
    @Query("SELECT * FROM Patient ORDER BY id") suspend fun patientsNow(): List<Patient>
    @Query("SELECT * FROM Visit ORDER BY createdAt DESC") fun visits(): Flow<List<Visit>>
    @Query("SELECT * FROM Visit ORDER BY createdAt DESC") suspend fun visitsNow(): List<Visit>
    @Query("SELECT * FROM Visit WHERE status = 'PENDING' ORDER BY createdAt") suspend fun pending(): List<Visit>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(v: Visit): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun savePatients(p: List<Patient>)
    @Query("SELECT * FROM Rate") fun rates(): Flow<List<Rate>>
    @Query("SELECT * FROM Rate") suspend fun ratesNow(): List<Rate>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveRates(r: List<Rate>)
}

@Database(entities = [Patient::class, Visit::class, Rate::class], version = 1, exportSchema = false)
@TypeConverters(Converters::class)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        @Volatile private var instance: AppDb? = null
        fun get(ctx: Context): AppDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "asha.db").build()
                .also { instance = it }
        }
    }
}

/** Made-up demo village "Rampur": 10 families. No real names, Aadhaar or phone numbers. Dates are relative to today. */
object DemoData {
    suspend fun seedIfEmpty(dao: AppDao) {
        if (dao.patientsNow().isNotEmpty()) return
        val t = LocalDate.now().toEpochDay()
        dao.savePatients(
            listOf(
                Patient(1, "Sunita Devi", "Ramesh ka parivaar", "PREG", lmpDay = t - 212),
                Patient(2, "Sunita Kumari", "Suresh ka parivaar", "PREG", lmpDay = t - 125),
                Patient(3, "Rekha Yadav", "Mohan ka parivaar", "PREG", lmpDay = t - 65),
                Patient(4, "Pooja Sharma", "Vinod ka parivaar", "MOTHER", birthDay = t - 7),
                Patient(5, "Pooja ka beta", "Pooja Sharma", "NEWBORN", birthDay = t - 7),
                Patient(6, "Anita ki beti", "Anita Verma", "NEWBORN", birthDay = t - 3),
                Patient(7, "Raju", "Meena Kumari ka beta", "CHILD", birthDay = t - 75),
                Patient(8, "Golu", "Geeta Devi ka beta", "CHILD", birthDay = t - 285),
                Patient(9, "Kavita Singh", "Ajay ka parivaar", "PREG", lmpDay = t - 255),
                Patient(10, "Lakshmi ka beta", "Lakshmi Bai", "NEWBORN", birthDay = t - 40),
                Patient(11, "Savitri Devi", "Ramu ka parivaar", "PREG", lmpDay = t - 160),
                Patient(12, "Chhotu", "Radha Rani ka beta", "CHILD", birthDay = t - 100),
            )
        )
        dao.saveRates(
            listOf(
                Rate("pregnancy_check", "Garbh jaanch (ANC)", 100),
                Rate("after_delivery", "Prasav ke baad jaanch (PNC)", 50),
                Rate("newborn", "Navjaat visit (HBNC)", 50),
                Rate("vaccination", "Teekakaran", 100),
                Rate("other", "Anya visit", 0),
            )
        )
        listOf(
            Visit(patientId = 1, day = t - 35, status = "SAVED", type = "pregnancy_check", pregMonth = 6, bpSys = 120, bpDia = 80, weightKg = 54.0, medsGiven = listOf("iron ki goli")),
            Visit(patientId = 3, day = t - 10, status = "SAVED", type = "pregnancy_check", pregMonth = 2, bpSys = 110, bpDia = 70, weightKg = 48.0),
            Visit(patientId = 7, day = t - 33, status = "SAVED", type = "vaccination", vaccines = listOf("Penta-1", "OPV-1")),
            Visit(patientId = 10, day = t - 12, status = "SAVED", type = "newborn", weightKg = 3.1),
            Visit(patientId = 11, day = t - 5, status = "SAVED", type = "pregnancy_check", pregMonth = 5, bpSys = 118, bpDia = 76, hb = 9.5),
        ).forEach { dao.save(it.copy(createdAt = (it.day) * 86_400_000L)) }
    }
}
