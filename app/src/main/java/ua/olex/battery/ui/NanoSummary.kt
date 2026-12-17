package ua.olex.battery.ui

import android.content.Context
import com.google.mlkit.common.MlKit
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal sealed interface Brief {
    data object Idle : Brief
    data object Checking : Brief
    data object DownloadOffer : Brief
    data object Downloading : Brief
    data object Summarizing : Brief
    data class Unavailable(val reason: String) : Brief
    data class Summary(val lines: List<String>) : Brief
}

// Extractive summarization. Only the ordered selection of measured facts may cross back into the UI.
internal fun selectedFacts(facts: List<String>, reply: String): List<String>? {
    val ids = reply.trim().uppercase().split(Regex("[,\\s]+"))
    if (ids.size !in 1..3 || ids.distinct().size != ids.size) return null
    return ids.map { token ->
        val letter = token.singleOrNull()?.takeIf { it in 'A'..'Z' } ?: return null
        facts.getOrNull(letter - 'A') ?: return null
    }
}

internal fun summaryPrompt(facts: List<String>) = buildString {
    appendLine("Choose the two observations that best explain how my phone battery has been behaving.")
    appendLine("Rank unusually high drain, slower charging or extra heat ahead of routine statistics.")
    appendLine("Avoid repeating a topic. Reply with only the chosen letters separated by a comma, most useful first.")
    facts.forEachIndexed { index, text -> appendLine("${'A' + index}. $text") }
}

internal object OnDevice {
    private var ready = false

    @Synchronized fun initialize(context: Context) {
        if (!ready) {
            MlKit.initialize(context.applicationContext)
            ready = true
        }
    }
}

private const val UNAVAILABLE = "Gemini Nano isn’t available right now. Your measurements are below."

internal suspend fun summarize(
    context: Context,
    facts: List<String>,
    download: Boolean,
    status: suspend (Brief) -> Unit,
): Brief = withContext(Dispatchers.IO) {
    try {
        OnDevice.initialize(context)
        val model = Generation.getClient()
        try {
            var availability = withTimeoutOrNull(12_000) { model.checkStatus() }
            if (availability == FeatureStatus.DOWNLOADABLE) {
                if (!download) return@withContext Brief.DownloadOffer
                status(Brief.Downloading)
                val result = withTimeoutOrNull(600_000) {
                    model.download().first { it is DownloadStatus.DownloadFailed || it is DownloadStatus.DownloadCompleted }
                }
                if (result !is DownloadStatus.DownloadCompleted)
                    return@withContext Brief.Unavailable("Model download didn’t finish. Check your connection and try again.")
                availability = withTimeoutOrNull(12_000) { model.checkStatus() }
            }
            if (availability == FeatureStatus.DOWNLOADING)
                return@withContext Brief.Unavailable("Android is downloading Gemini Nano. Try again later.")
            if (availability != FeatureStatus.AVAILABLE) return@withContext Brief.Unavailable(UNAVAILABLE)
            status(Brief.Summarizing)
            val request = generateContentRequest(TextPart(summaryPrompt(facts))) {
                temperature = 0.1f
                maxOutputTokens = 32
            }
            val reply = withTimeoutOrNull(30_000) { model.generateContent(request).candidates.firstOrNull()?.text }
            reply?.let { selectedFacts(facts, it) }?.let { Brief.Summary(it) }
                ?: Brief.Unavailable("Couldn’t verify the summary. Your measurements are below.")
        } finally {
            model.close()
        }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: GenAiException) {
        Brief.Unavailable(when (error.errorCode) {
            GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED -> "Android paused AI to save battery. Try again later."
            GenAiException.ErrorCode.NOT_ENOUGH_DISK_SPACE -> "Free some storage to download Gemini Nano."
            GenAiException.ErrorCode.BUSY -> "Gemini Nano is busy. Try again later."
            else -> UNAVAILABLE
        })
    } catch (_: Exception) {
        Brief.Unavailable(UNAVAILABLE)
    }
}
