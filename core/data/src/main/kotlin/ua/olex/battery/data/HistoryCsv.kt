package ua.olex.battery.data

import java.io.Writer
import java.time.Instant

suspend fun BatteryDatabase.writeHistoryCsv(writer: Writer, batchSize: Int = 512) {
    require(batchSize in 1..512)
    val dao = readings()
    writer.write("session_id,charger,time_utc,level_percent,counter_uah,current_ua,voltage_mv,temperature_c,state,plug\r\n")
    val through = dao.lastExportId() ?: return
    var after = 0L
    while (after < through) {
        val page = dao.exportPage(after, through, batchSize)
        if (page.isEmpty()) return
        for (row in page) {
            writer.write(listOf(
                row.sessionId,
                row.charger?.let(::escapeLabel),
                Instant.ofEpochMilli(row.timeMs),
                row.level,
                row.counterUah,
                row.currentUa,
                row.voltageMv,
                row.temperatureC,
                row.state,
                row.plug,
            ).joinToString(",") { it?.toString().orEmpty() })
            writer.write("\r\n")
        }
        after = page.last().id
    }
}

private fun escapeLabel(value: String): String {
    val safe = if (value.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'$value" else value
    return "\"${safe.replace("\"", "\"\"")}\""
}
