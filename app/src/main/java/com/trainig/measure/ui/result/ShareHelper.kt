package com.trainig.measure.ui.result

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.content.FileProvider
import com.trainig.measure.R
import com.trainig.measure.core.UnitFormatter
import com.trainig.measure.core.model.MeasurementResult
import com.trainig.measure.ui.AnnotationRenderer
import com.trainig.measure.ui.Labels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Shares the annotated (card-blurred) image plus the values as text via the system share sheet. */
object ShareHelper {

    suspend fun share(context: Context, result: MeasurementResult, image: Bitmap, fmt: UnitFormatter, name: String) {
        val file = withContext(Dispatchers.Default) {
            val bmp = image.copy(Bitmap.Config.ARGB_8888, true)
            val canvas = Canvas(bmp)
            val density = maxOf(1f, bmp.width / 500f)
            AnnotationRenderer(density).draw(canvas, AnnotationRenderer.Mapping(result, 1f, 0f, 0f), fmt, null)
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val f = File(dir, "measure_${System.currentTimeMillis()}.jpg")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bmp.recycle()
            f
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val text = buildString {
            if (name.isNotBlank()) append(name).append('\n')
            val shown = result.visibleObjects
            for (i in shown) {
                if (result.objects.size > 1) append(context.getString(R.string.result_object_n, i + 1)).append('\n')
                append(Labels.summary(context, result.objects[i], fmt))
            }
            append(context.getString(R.string.share_footer))
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.share_subject, name.ifBlank { context.getString(R.string.history_unnamed) }))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, context.getString(R.string.share_title)))
    }
}
