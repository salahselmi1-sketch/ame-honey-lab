package ps.ame.honeylab.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SampleEntity::class, PhotoEntity::class, MeasurementEntity::class, ChangeLogEntity::class, SessionEntity::class,
        CalibrationEntity::class, RuleEntity::class, LimitEntity::class, HoneyTypeEntity::class, ReferenceValueEntity::class,
        ReferenceMediaEntity::class, SpectrumEntity::class, TrainingSampleEntity::class, ModelEntity::class, PollenLabelEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class LabDatabase : RoomDatabase() {
    abstract fun dao(): LabDao

    companion object {
        const val NAME = "ame_honey_lab.db"
        @Volatile private var instance: LabDatabase? = null

        fun get(context: Context): LabDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, LabDatabase::class.java, NAME).build().also { instance = it }
        }

        /** Closes the singleton (used before restoring a backup). */
        fun closeInstance() = synchronized(this) { instance?.close(); instance = null }
    }
}
