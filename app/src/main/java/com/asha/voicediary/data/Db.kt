package com.asha.voicediary.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject
import java.time.LocalDate

/**
 * kind: PREG (pregnant), MOTHER (delivered, PNC), NEWBORN, CHILD, EC (eligible couple, wife 15-44).
 * birthDay = date of birth (child) or date of delivery (mother). homeBirth picks the PNC schedule.
 */
@Entity
data class Patient(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val family: String,
    val kind: String,
    val lmpDay: Long? = null,
    val birthDay: Long? = null,
    val homeBirth: Boolean = false,
    val motherId: Long? = null,
) {
    val fullName get() = if (kind == "NEWBORN" || kind == "CHILD") "$name ($family)" else name
}

/**
 * The single source of truth: one filled register form. Every register, the due list and the
 * incentive claim are views of this.
 * form: a form id from asha-forms.json. values: field id -> value (see logic/Forms.kt for the encoding).
 * status: SAVED (confirmed). Visits waiting for internet or answers live in [PendingVisit] until she confirms.
 * danger: ids of fired danger rules. flags: required fields still missing after the questions.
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
    val form: String = "",
    val values: Map<String, String> = emptyMap(),
    val danger: List<String> = emptyList(),
    val flags: List<String> = emptyList(),
)

enum class PendingStatus { RECORDED, TRANSCRIBING, NEEDS_ANSWERS, FAILED, DONE }

/**
 * The offline queue: a visit she has spoken but not confirmed. Nothing here is in the register.
 * audioPath "" = no recording (queued from a live visit, or already deleted). [transcribed] = transcript is final,
 * not the rough offline one. extractedJson = Extraction.toJson(). State changes: logic/Pending.kt.
 */
@Entity
data class PendingVisit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val audioPath: String = "",
    val recordedAt: Long = System.currentTimeMillis(),
    val durationSec: Int = 0,
    val status: PendingStatus = PendingStatus.RECORDED,
    val transcript: String = "",
    val transcribed: Boolean = false,
    val extractedJson: String = "",
    val missingFields: List<String> = emptyList(),
    val offlineAlertShown: Boolean = false,
    val errorMessage: String = "",
    val expiryWarnedAt: Long = 0,
)

class Converters {
    @TypeConverter fun fromList(l: List<String>) = l.joinToString("\u001F")
    @TypeConverter fun toList(s: String) = if (s.isEmpty()) emptyList() else s.split("\u001F")
    @TypeConverter fun fromMap(m: Map<String, String>) = JSONObject(m).toString()
    @TypeConverter fun toMap(s: String): Map<String, String> = JSONObject(s).let { o -> o.keys().asSequence().associateWith { o.getString(it) } }
}

@Dao
interface AppDao {
    @Query("SELECT * FROM Patient ORDER BY id") fun patients(): Flow<List<Patient>>
    @Query("SELECT * FROM Patient ORDER BY id") suspend fun patientsNow(): List<Patient>
    @Query("SELECT * FROM Visit ORDER BY day DESC, createdAt DESC") fun visits(): Flow<List<Visit>>
    @Query("SELECT * FROM Visit ORDER BY day DESC, createdAt DESC") suspend fun visitsNow(): List<Visit>
    @Query("SELECT * FROM PendingVisit WHERE status != 'DONE' ORDER BY recordedAt") fun pending(): Flow<List<PendingVisit>>
    @Query("SELECT * FROM PendingVisit WHERE status != 'DONE' ORDER BY recordedAt") suspend fun pendingNow(): List<PendingVisit>
    @Query("SELECT * FROM PendingVisit WHERE id = :id") suspend fun pendingById(id: Long): PendingVisit?
    @Insert suspend fun insertPending(p: PendingVisit): Long
    @Update suspend fun updatePending(p: PendingVisit)
    @Query("DELETE FROM PendingVisit WHERE id = :id") suspend fun deletePending(id: Long)
    @Query("UPDATE PendingVisit SET status = 'RECORDED' WHERE status = 'TRANSCRIBING'") suspend fun resetInterrupted()
    @Query("UPDATE PendingVisit SET transcript = :text WHERE id = :id AND transcribed = 0") suspend fun setOfflineTranscript(id: Long, text: String)
    @Query("UPDATE PendingVisit SET offlineAlertShown = 1 WHERE id = :id") suspend fun setAlertShown(id: Long)

    /** Sync's result, unless she discarded or finished the visit meanwhile. Keeps an alert shown during the sync. */
    @Transaction suspend fun finishSync(p: PendingVisit) {
        val now = pendingById(p.id) ?: return
        if (now.status == PendingStatus.TRANSCRIBING) updatePending(p.copy(offlineAlertShown = now.offlineAlertShown))
    }
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun save(v: Visit): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun savePatient(p: Patient): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun savePatients(p: List<Patient>)
}

@Database(entities = [Patient::class, Visit::class, PendingVisit::class], version = 4, exportSchema = false)
@TypeConverters(Converters::class)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        @Volatile private var instance: AppDb? = null

        /** Adds the PendingVisit queue and moves the old queue (Visit rows with status PENDING) into it. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `PendingVisit` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `audioPath` TEXT NOT NULL, " +
                    "`recordedAt` INTEGER NOT NULL, `durationSec` INTEGER NOT NULL, `status` TEXT NOT NULL, `transcript` TEXT NOT NULL, " +
                    "`transcribed` INTEGER NOT NULL, `extractedJson` TEXT NOT NULL, `missingFields` TEXT NOT NULL, " +
                    "`offlineAlertShown` INTEGER NOT NULL, `errorMessage` TEXT NOT NULL, `expiryWarnedAt` INTEGER NOT NULL)")
                db.execSQL("INSERT INTO PendingVisit (audioPath, recordedAt, durationSec, status, transcript, transcribed, extractedJson, " +
                    "missingFields, offlineAlertShown, errorMessage, expiryWarnedAt) SELECT COALESCE(audioPath, ''), createdAt, 0, 'RECORDED', " +
                    "transcript, transcript != '', '', '', 0, '', 0 FROM Visit WHERE status = 'PENDING'")
                db.execSQL("DELETE FROM Visit WHERE status = 'PENDING'")
            }
        }
        fun get(ctx: Context): AppDb = instance ?: synchronized(this) {
            // Versions 1-2 were never used in the field; every later change needs a migration so nothing is wiped.
            instance ?: Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "asha.db")
                .addMigrations(MIGRATION_3_4).fallbackToDestructiveMigrationFrom(dropAllTables = true, 1, 2).build()
                .also { instance = it }
        }
    }
}

/** Made-up demo village "Rampur": 10 families. No real names, Aadhaar or phone numbers. Dates are relative to today. */
object DemoData {
    /** The demo village. Also used by the debug test-sentence runner, so its results don't depend on saved data. */
    fun patients(t: Long) = listOf(
        Patient(1, "Sunita Devi", "Ramesh ka parivaar", "PREG", lmpDay = t - 212),      // 30 weeks: ANC 3 due
        Patient(2, "Sunita Kumari", "Suresh ka parivaar", "PREG", lmpDay = t - 125),    // 17 weeks: ANC 2 due
        Patient(3, "Rekha Yadav", "Mohan ka parivaar", "PREG", lmpDay = t - 65),        // 9 weeks: ANC 1 done
        Patient(4, "Pooja Sharma", "Vinod ka parivaar", "MOTHER", birthDay = t - 7),    // PHC birth, PNC day 7 due
        Patient(5, "Pooja ka beta", "Pooja Sharma", "NEWBORN", birthDay = t - 7, motherId = 4),
        Patient(6, "Anita Verma", "Rakesh ka parivaar", "MOTHER", birthDay = t - 3, homeBirth = true), // home birth, day 3
        Patient(7, "Anita ki beti", "Anita Verma", "NEWBORN", birthDay = t - 3, homeBirth = true, motherId = 6),
        Patient(8, "Raju", "Meena Kumari ka beta", "CHILD", birthDay = t - 95),          // HBYC 3 months due
        Patient(9, "Meena Kumari", "Raju ki maa", "EC"),
        Patient(10, "Golu", "Geeta Devi ka beta", "CHILD", birthDay = t - 186),         // HBYC 6 months due
        Patient(11, "Geeta Devi", "Golu ki maa", "EC"),
        Patient(12, "Kamla Singh", "Ajay ka parivaar", "PREG", lmpDay = t - 255),      // 36 weeks: ANC 4 due
        Patient(13, "Lakshmi Bai", "Shankar ka parivaar", "MOTHER", birthDay = t - 30),
        Patient(14, "Lakshmi ka beta", "Lakshmi Bai", "NEWBORN", birthDay = t - 30, motherId = 13),
        Patient(15, "Savitri Devi", "Ramu ka parivaar", "PREG", lmpDay = t - 160),      // 22 weeks: ANC 2 done
    )

    suspend fun seedIfEmpty(dao: AppDao) {
        if (dao.patientsNow().isNotEmpty()) return
        val t = LocalDate.now().toEpochDay()
        dao.savePatients(patients(t))
        fun v(p: Long, ago: Long, form: String, vararg kv: Pair<String, String>) =
            Visit(patientId = p, day = t - ago, createdAt = (t - ago) * 86_400_000L, status = "SAVED", form = form, values = mapOf(*kv))
        listOf(
            v(1, 35, "anc_visit", "anc_number" to "2", "weeks_pregnant" to "25", "weight_kg" to "54", "bp_systolic" to "120",
                "bp_diastolic" to "80", "ifa_tablets" to "100", "foetal_movement" to "normal", "symptoms" to "none"),
            v(3, 10, "anc_visit", "anc_number" to "1", "weeks_pregnant" to "7", "weight_kg" to "48", "bp_systolic" to "110",
                "bp_diastolic" to "70", "folic_acid_tablets" to "30", "symptoms" to "none"),
            v(15, 5, "anc_visit", "anc_number" to "2", "weeks_pregnant" to "22", "weight_kg" to "52", "bp_systolic" to "118",
                "bp_diastolic" to "76", "hb_gm" to "9.5", "ifa_tablets" to "200", "foetal_movement" to "normal", "symptoms" to "none")
                .copy(danger = listOf("anc_moderate_anaemia")),
            v(4, 7, "delivery_outcome", "delivery_date" to LocalDate.ofEpochDay(t - 7).toString(), "delivery_place" to "phc",
                "conducted_by" to "staff_nurse", "delivery_type" to "normal", "live_births" to "1", "baby_sex" to "male",
                "term" to "full_term", "cried_at_birth" to "yes", "birth_weight_kg" to "2.9", "breastfed_within_1h" to "yes",
                "birth_doses" to "bcg,opv_0,hep_b_0,vitamin_k"),
            v(4, 4, "pnc_hbnc_visit", "visit_day" to "3", "pads_per_day" to "3", "mother_danger_signs" to "none",
                "baby_temp_f" to "98.4", "feeding" to "9", "feeding_stopped" to "no", "chest_indrawing" to "no",
                "jaundice" to "none", "cord" to "normal", "baby_danger_signs" to "none"),
            v(13, 2, "pnc_hbnc_visit", "visit_day" to "28", "pads_per_day" to "1", "mother_danger_signs" to "none",
                "baby_weight_kg" to "3.6", "baby_temp_f" to "98.6", "feeding" to "10", "feeding_stopped" to "no",
                "chest_indrawing" to "no", "jaundice" to "none", "baby_danger_signs" to "none"),
            v(11, 33, "eligible_couple_followup", "living_children" to "1 beta", "youngest_child_age" to "5 mahine",
                "contraceptive_in_use" to "oral_pills", "pregnancy_suspected" to "no"),
        ).forEach { dao.save(it) }
    }
}
