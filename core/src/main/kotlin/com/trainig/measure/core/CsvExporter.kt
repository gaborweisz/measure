package com.trainig.measure.core

import com.trainig.measure.core.model.MeasurementResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** One saved measurement for export. */
data class ExportItem(val name: String, val createdAt: Long, val result: MeasurementResult)

/** Machine-readable CSV (dot decimal separator, ISO dates, mm), one row per value. */
object CsvExporter {

    private val header = listOf(
        "name", "date", "reference", "object", "label", "role", "shape", "quantity", "value", "uncertainty", "unit", "low_confidence",
    )

    fun export(items: List<ExportItem>): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).apply { timeZone = TimeZone.getDefault() }
        val sb = StringBuilder()
        sb.append(header.joinToString(",")).append("\r\n")
        fun row(vararg cells: Any?) {
            sb.append(cells.joinToString(",") { escape(it?.toString() ?: "") }).append("\r\n")
        }
        fun num(v: Double) = String.format(Locale.US, "%.3f", v)
        for (item in items) {
            val date = iso.format(Date(item.createdAt))
            val ref = item.result.context.reference.let { r -> r.coinId ?: r.kind.name.lowercase() }
            item.result.objects.forEachIndexed { oi, obj ->
                if (!item.result.isVisible(oi)) return@forEachIndexed
                val lc = obj.lowConfidence
                row(item.name, date, ref, oi + 1, "A", "outline", "overall", "width", num(obj.overallWidth.value), num(obj.overallWidth.uncertainty), "mm", lc)
                row(item.name, date, ref, oi + 1, "A", "outline", "overall", "height", num(obj.overallHeight.value), num(obj.overallHeight.uncertainty), "mm", lc)
                for (s in obj.shapes.filter { !it.hidden }) {
                    for (d in s.dims) {
                        val unit = when (d.kind.name) { "SIDES" -> "count"; "AREA" -> "mm2"; else -> "mm" }
                        row(item.name, date, ref, oi + 1, s.label, s.role.name.lowercase(), s.type.name.lowercase(),
                            d.kind.name.lowercase(), num(d.value), num(d.uncertainty), unit, lc)
                    }
                }
                for (p in obj.positions) {
                    row(item.name, date, ref, oi + 1, p.label, "hole", "position", "offset_x", num(p.dx.value), num(p.dx.uncertainty), "mm", lc)
                    row(item.name, date, ref, oi + 1, p.label, "hole", "position", "offset_y", num(p.dy.value), num(p.dy.uncertainty), "mm", lc)
                    row(item.name, date, ref, oi + 1, p.label, "hole", "position", "narrowest_wall", num(p.narrowestWall.value), num(p.narrowestWall.uncertainty), "mm", lc)
                }
                for (c in obj.centerDistances) {
                    row(item.name, date, ref, oi + 1, "${c.from}-${c.to}", "hole", "position", "centre_distance", num(c.distance.value), num(c.distance.uncertainty), "mm", lc)
                }
                obj.ring?.let { r ->
                    row(item.name, date, ref, oi + 1, "ring", "", "", "inner_diameter", num(r.innerDiameter.value), num(r.innerDiameter.uncertainty), "mm", lc)
                    row(item.name, date, ref, oi + 1, "ring", "", "", "size_eu", r.eu, "", "", lc)
                    row(item.name, date, ref, oi + 1, "ring", "", "", "size_us", r.us.joinToString("/"), "", "", lc)
                    row(item.name, date, ref, oi + 1, "ring", "", "", "size_uk", r.uk.joinToString("/"), "", "", lc)
                }
            }
        }
        return sb.toString()
    }

    private fun escape(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}
