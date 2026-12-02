package ps.ame.honeylab.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LabDao {
    // Samples
    @Query("SELECT * FROM samples ORDER BY updatedMs DESC") fun samples(): Flow<List<SampleEntity>>
    @Query("SELECT * FROM samples ORDER BY updatedMs DESC") suspend fun samplesOnce(): List<SampleEntity>
    @Query("SELECT * FROM samples WHERE id = :id") suspend fun sample(id: Long): SampleEntity?
    @Query("SELECT * FROM samples WHERE id = :id") fun sampleFlow(id: Long): Flow<SampleEntity?>
    @Insert suspend fun insertSample(s: SampleEntity): Long
    @Update suspend fun updateSample(s: SampleEntity)
    @Delete suspend fun deleteSample(s: SampleEntity)

    // Photos
    @Query("SELECT * FROM photos WHERE sampleId = :sampleId ORDER BY takenMs DESC") fun photos(sampleId: Long): Flow<List<PhotoEntity>>
    @Query("SELECT * FROM photos WHERE sampleId = :sampleId ORDER BY takenMs DESC") suspend fun photosOnce(sampleId: Long): List<PhotoEntity>
    @Insert suspend fun insertPhoto(p: PhotoEntity): Long

    // Measurements
    @Query("SELECT * FROM measurements WHERE sampleId = :sampleId ORDER BY timestampMs DESC") fun measurements(sampleId: Long): Flow<List<MeasurementEntity>>
    @Query("SELECT * FROM measurements WHERE sampleId = :sampleId ORDER BY timestampMs DESC") suspend fun measurementsOnce(sampleId: Long): List<MeasurementEntity>
    @Query("SELECT * FROM measurements WHERE approved = 1") suspend fun allApprovedMeasurements(): List<MeasurementEntity>
    @Query("SELECT * FROM measurements WHERE id = :id") suspend fun measurement(id: Long): MeasurementEntity?
    @Insert suspend fun insertMeasurement(m: MeasurementEntity): Long
    @Update suspend fun updateMeasurement(m: MeasurementEntity)
    @Delete suspend fun deleteMeasurement(m: MeasurementEntity)
    @Query("DELETE FROM measurements WHERE sampleId = :sampleId") suspend fun deleteMeasurementsOf(sampleId: Long)
    @Query("DELETE FROM photos WHERE sampleId = :sampleId") suspend fun deletePhotosOf(sampleId: Long)

    // Change log
    @Insert suspend fun log(c: ChangeLogEntity)
    @Query("SELECT * FROM change_log WHERE entityType = :type AND entityId = :id ORDER BY timeMs DESC") fun changes(type: String, id: String): Flow<List<ChangeLogEntity>>

    // Sessions
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveSession(s: SessionEntity)
    @Query("SELECT * FROM sessions WHERE id = :id") suspend fun session(id: String): SessionEntity?
    @Query("SELECT * FROM sessions WHERE state NOT IN ('APPROVED','CANCELLED') ORDER BY updatedMs DESC") fun openSessions(): Flow<List<SessionEntity>>

    // Calibrations
    @Query("SELECT * FROM calibrations ORDER BY createdMs DESC") fun calibrations(): Flow<List<CalibrationEntity>>
    @Query("SELECT * FROM calibrations WHERE kind = :kind AND active = 1 ORDER BY createdMs DESC LIMIT 1") suspend fun latestCalibration(kind: String): CalibrationEntity?
    @Query("SELECT * FROM calibrations WHERE kind = :kind ORDER BY createdMs DESC") suspend fun calibrationsOf(kind: String): List<CalibrationEntity>
    @Insert suspend fun insertCalibration(c: CalibrationEntity): Long
    @Update suspend fun updateCalibration(c: CalibrationEntity)
    @Delete suspend fun deleteCalibration(c: CalibrationEntity)

    // Rules & limits
    @Query("SELECT * FROM rules ORDER BY builtIn DESC, id") fun rules(): Flow<List<RuleEntity>>
    @Query("SELECT * FROM rules") suspend fun rulesOnce(): List<RuleEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertRule(r: RuleEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertRulesIfAbsent(r: List<RuleEntity>)
    @Query("DELETE FROM rules WHERE id = :id") suspend fun deleteRule(id: String)

    @Query("SELECT * FROM limits ORDER BY id") fun limits(): Flow<List<LimitEntity>>
    @Query("SELECT * FROM limits") suspend fun limitsOnce(): List<LimitEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertLimit(l: LimitEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertLimitsIfAbsent(l: List<LimitEntity>)
    @Query("DELETE FROM limits WHERE id = :id") suspend fun deleteLimit(id: String)

    // Honey types
    @Query("SELECT * FROM honey_types ORDER BY id") fun honeyTypes(): Flow<List<HoneyTypeEntity>>
    @Query("SELECT * FROM honey_types") suspend fun honeyTypesOnce(): List<HoneyTypeEntity>
    @Query("SELECT * FROM honey_types WHERE id = :id") suspend fun honeyType(id: String): HoneyTypeEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertHoneyType(t: HoneyTypeEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertHoneyTypesIfAbsent(t: List<HoneyTypeEntity>)
    @Query("SELECT * FROM reference_values WHERE honeyTypeId = :typeId") fun referenceValues(typeId: String): Flow<List<ReferenceValueEntity>>
    @Query("SELECT * FROM reference_values WHERE honeyTypeId = :typeId") suspend fun referenceValuesOnce(typeId: String): List<ReferenceValueEntity>
    @Insert suspend fun insertReferenceValue(v: ReferenceValueEntity): Long
    @Delete suspend fun deleteReferenceValue(v: ReferenceValueEntity)
    @Query("SELECT * FROM reference_media WHERE honeyTypeId = :typeId") fun referenceMedia(typeId: String): Flow<List<ReferenceMediaEntity>>
    @Insert suspend fun insertReferenceMedia(m: ReferenceMediaEntity): Long

    // Spectra
    @Query("SELECT * FROM spectra ORDER BY createdMs DESC") fun spectra(): Flow<List<SpectrumEntity>>
    @Query("SELECT * FROM spectra WHERE isReference = 1 AND honeyTypeId = :typeId") suspend fun referenceSpectra(typeId: String): List<SpectrumEntity>
    @Insert suspend fun insertSpectrum(s: SpectrumEntity): Long
    @Delete suspend fun deleteSpectrum(s: SpectrumEntity)

    // Training & models
    @Query("SELECT * FROM training_samples WHERE task = :task ORDER BY createdMs DESC") fun trainingSamples(task: String): Flow<List<TrainingSampleEntity>>
    @Query("SELECT * FROM training_samples WHERE task = :task") suspend fun trainingSamplesOnce(task: String): List<TrainingSampleEntity>
    @Query("SELECT * FROM training_samples") suspend fun allTrainingSamples(): List<TrainingSampleEntity>
    @Insert suspend fun insertTrainingSample(t: TrainingSampleEntity): Long
    @Update suspend fun updateTrainingSample(t: TrainingSampleEntity)
    @Query("SELECT * FROM models ORDER BY task, version DESC") fun models(): Flow<List<ModelEntity>>
    @Query("SELECT * FROM models") suspend fun modelsOnce(): List<ModelEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertModel(m: ModelEntity)

    // Pollen
    @Query("SELECT * FROM pollen_labels ORDER BY createdMs DESC") fun pollenLabels(): Flow<List<PollenLabelEntity>>
    @Insert suspend fun insertPollenLabel(p: PollenLabelEntity): Long
    @Update suspend fun updatePollenLabel(p: PollenLabelEntity)
}
