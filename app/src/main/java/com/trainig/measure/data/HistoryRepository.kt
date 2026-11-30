package com.trainig.measure.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.trainig.measure.core.CsvExporter
import com.trainig.measure.core.ExportItem
import com.trainig.measure.core.MeasurementCore
import com.trainig.measure.core.model.Dimension
import com.trainig.measure.core.model.MeasurementResult
import com.trainig.measure.data.db.MeasurementDao
import com.trainig.measure.data.db.MeasurementEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Values shown in list rows; stored in mm and formatted per unit/locale at display time. */
@Serializable
data class Summary(
    val outlineType: String,
    val main: List<Dimension>,
    val holes: Int,
    val ringUs: List<Double> = emptyList(),
    val ringEu: Double? = null,
    val lowConfidence: Boolean = false,
)

data class HistoryItem(val entity: MeasurementEntity, val summary: Summary)

/** Saved measurements: Room rows + app-private image/JSON files. Nothing leaves the device. */
@Singleton
class HistoryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: MeasurementDao,
) {
    private val dir: File get() = File(context.filesDir, "measurements").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }

    fun observeAll(): Flow<List<MeasurementEntity>> = dao.observeAll()
    fun observeRecent(limit: Int): Flow<List<MeasurementEntity>> = dao.observeRecent(limit)

    fun summaryOf(e: MeasurementEntity): Summary =
        runCatching { json.decodeFromString(Summary.serializer(), e.summaryJson) }.getOrElse { Summary("", emptyList(), 0) }

    private fun summarise(r: MeasurementResult): Summary {
        val obj = r.current ?: return Summary("", emptyList(), 0)
        val outline = obj.outline
        val main = when {
            outline.dims.any { it.kind.name == "DIAMETER" } -> outline.dims.filter { it.kind.name == "DIAMETER" }
            else -> listOf(obj.overallWidth, obj.overallHeight)
        }
        return Summary(
            outlineType = outline.type.name,
            main = main,
            holes = obj.shapes.count { it.role.name == "HOLE" && !it.hidden },
            ringUs = obj.ring?.us ?: emptyList(),
            ringEu = obj.ring?.eu,
            lowConfidence = obj.lowConfidence,
        )
    }

    /** Saves a new measurement, or overwrites [existingId]. Returns the row id. */
    suspend fun save(result: MeasurementResult, image: Bitmap, name: String, existingId: Long? = null): Long =
        withContext(Dispatchers.IO) {
            val existing = existingId?.let { dao.get(it) }
            val base = existing?.let { File(it.resultPath).nameWithoutExtension } ?: UUID.randomUUID().toString()
            val img = File(dir, "$base.jpg")
            val thumb = File(dir, "${base}_thumb.jpg")
            val res = File(dir, "$base.json")
            img.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            val scale = 256f / maxOf(image.width, image.height)
            val t = Bitmap.createScaledBitmap(image, (image.width * scale).toInt().coerceAtLeast(1), (image.height * scale).toInt().coerceAtLeast(1), true)
            thumb.outputStream().use { t.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            res.writeText(MeasurementCore.encode(result))
            val summary = json.encodeToString(Summary.serializer(), summarise(result))
            if (existing != null) {
                dao.update(existing.copy(name = name, summaryJson = summary))
                existing.id
            } else {
                dao.insert(
                    MeasurementEntity(
                        name = name,
                        createdAt = result.createdAt,
                        imagePath = img.absolutePath,
                        thumbPath = thumb.absolutePath,
                        resultPath = res.absolutePath,
                        summaryJson = summary,
                    )
                )
            }
        }

    suspend fun load(id: Long): Triple<MeasurementEntity, MeasurementResult, Bitmap>? = withContext(Dispatchers.IO) {
        val e = dao.get(id) ?: return@withContext null
        val result = runCatching { MeasurementCore.decode(File(e.resultPath).readText()) }.getOrNull() ?: return@withContext null
        val bmp = BitmapFactory.decodeFile(e.imagePath) ?: return@withContext null
        Triple(e, result, bmp)
    }

    suspend fun rename(id: Long, name: String) = dao.rename(id, name)

    suspend fun delete(id: Long) = withContext(Dispatchers.IO) {
        dao.get(id)?.let { e ->
            listOf(e.imagePath, e.thumbPath, e.resultPath).forEach { File(it).delete() }
        }
        dao.delete(id)
    }

    suspend fun exportCsv(): String = withContext(Dispatchers.IO) {
        val items = dao.all().mapNotNull { e ->
            runCatching { ExportItem(e.name, e.createdAt, MeasurementCore.decode(File(e.resultPath).readText())) }.getOrNull()
        }
        CsvExporter.export(items)
    }
}
