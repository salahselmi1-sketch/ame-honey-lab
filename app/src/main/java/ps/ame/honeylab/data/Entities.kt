package ps.ame.honeylab.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "samples", indices = [Index("sampleCode", unique = true)])
data class SampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val apiaryName: String = "",
    val hiveNumber: String = "",
    val batchNumber: String = "",
    val sampleCode: String = "",
    val extractionDateMs: Long? = null,
    val productionLocation: String = "",
    val expectedFloralSource: String = "",
    val honeyTypeId: String? = null,
    val productionWeightKg: Double? = null,
    val temperatureC: Double? = null,
    val feedingStatus: String = "",
    val storageConditions: String = "",
    val recheckDateMs: Long? = null,
    val season: String = "",
    val notes: String = "",
    val createdMs: Long = System.currentTimeMillis(),
    val updatedMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "photos", indices = [Index("sampleId")])
data class PhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sampleId: Long,
    val path: String,
    val kind: String,
    val takenMs: Long = System.currentTimeMillis(),
)

/** One stored result. Only rows with approved = true are used by the inference engine and reports. */
@Entity(tableName = "measurements", indices = [Index("sampleId"), Index("parameterKey")])
data class MeasurementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sampleId: Long,
    val sessionId: String? = null,
    val parameterKey: String,
    val value: Double,
    val unit: String,
    val provenance: String,
    val uncertainty: Double? = null,
    val method: String = "",
    val calibrated: Boolean = false,
    val calibrationId: Long? = null,
    val temperatureC: Double? = null,
    val instrument: String = "",
    val approved: Boolean = false,
    val note: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "change_log", indices = [Index("entityType", "entityId")])
data class ChangeLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entityType: String,
    val entityId: String,
    val field: String,
    val oldValue: String?,
    val newValue: String?,
    val reason: String = "",
    val timeMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: String,
    val sampleId: Long?,
    val labKey: String,
    val snapshotJson: String,
    val state: String,
    val updatedMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "calibrations")
data class CalibrationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val name: String,
    val dataJson: String,
    val residual: Double? = null,
    val createdMs: Long = System.currentTimeMillis(),
    val validUntilMs: Long,
    val notes: String = "",
    val active: Boolean = true,
)

@Entity(tableName = "rules")
data class RuleEntity(
    @PrimaryKey val id: String,
    val json: String,
    val enabled: Boolean,
    val builtIn: Boolean,
    val updatedMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "limits")
data class LimitEntity(
    @PrimaryKey val id: String,
    val json: String,
    val verified: Boolean,
    val enabled: Boolean,
    val updatedMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "honey_types")
data class HoneyTypeEntity(
    @PrimaryKey val id: String,
    val nameEn: String,
    val nameAr: String,
    val botanicalSource: String,
    val category: String,
    val scopesCsv: String,
    val region: String = "",
    val season: String = "",
    val notes: String = "",
)

/** A documented reference value for a honey type. A citation is mandatory. */
@Entity(tableName = "reference_values", indices = [Index("honeyTypeId")])
data class ReferenceValueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val honeyTypeId: String,
    val parameterKey: String,
    val value: Double,
    val unit: String,
    val citation: String,
    val sampleId: Long? = null,
    val createdMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "reference_media", indices = [Index("honeyTypeId")])
data class ReferenceMediaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val honeyTypeId: String,
    val kind: String, // photo | pollen
    val path: String,
    val caption: String,
    val citation: String,
)

@Entity(tableName = "spectra")
data class SpectrumEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: String, // DARK | BLANK | SAMPLE | ABSORBANCE
    val sampleId: Long? = null,
    val honeyTypeId: String? = null,
    val isReference: Boolean = false,
    val wavelengthsCsv: String,
    val valuesCsv: String,
    val calibrationId: Long? = null,
    val createdMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "training_samples")
data class TrainingSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val task: String,
    val featuresCsv: String,
    val featureNamesCsv: String,
    val label: String,
    val review: String, // PENDING | APPROVED | REJECTED
    val mediaPath: String? = null,
    val labEvidence: String = "",
    val createdMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "models")
data class ModelEntity(
    @PrimaryKey val id: String,
    val task: String,
    val version: Int,
    val origin: String,
    val sha256: String,
    val status: String,
    val accuracy: Double? = null,
    val testSize: Int? = null,
    val path: String? = null,
    val labelsCsv: String = "",
    val payloadJson: String = "",
    val createdMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "pollen_labels")
data class PollenLabelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sampleId: Long?,
    val imagePath: String,
    val particleIndex: Int,
    val cx: Double,
    val cy: Double,
    val diameterUm: Double?,
    val taxon: String,
    val source: String,
    val createdMs: Long = System.currentTimeMillis(),
)
