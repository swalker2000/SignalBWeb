package su.lpkm.signalbweb.service

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import su.lpkm.signalbweb.domain.DeviceUploadSettings
import su.lpkm.signalbweb.repo.DeviceUploadSettingsRepository
import su.lpkm.signalbweb.web.ApiException

@Service
class DeviceUploadService(
    private val settings: DeviceUploadSettingsRepository,
) {
    @Transactional
    fun current(): DeviceUploadSettings =
        settings.findById(SETTINGS_ID).orElseGet {
            settings.save(DeviceUploadSettings(id = SETTINGS_ID))
        }

    @Transactional(readOnly = true)
    fun snapshot(): Map<String, Any?> {
        val row = settings.findById(SETTINGS_ID).orElse(null)
        return dto(row ?: DeviceUploadSettings(id = SETTINGS_ID))
    }

    @Transactional
    fun update(batchSizeRaw: Any?, intervalRaw: Any?): Map<String, Any?> {
        val batchSize = intValue(batchSizeRaw) ?: throw ApiException(400, "Укажите размер пачки")
        val interval = intValue(intervalRaw) ?: throw ApiException(400, "Укажите интервал отправки")
        if (batchSize !in MIN_BATCH..MAX_BATCH) {
            throw ApiException(400, "Размер пачки: от $MIN_BATCH до $MAX_BATCH точек")
        }
        if (interval !in MIN_INTERVAL..MAX_INTERVAL) {
            throw ApiException(400, "Интервал отправки: от $MIN_INTERVAL до $MAX_INTERVAL секунд")
        }
        val row = current()
        row.uploadBatchSize = batchSize
        row.uploadIntervalSeconds = interval
        return dto(settings.save(row))
    }

    fun dto(row: DeviceUploadSettings) = mapOf(
        "uploadBatchSize" to row.uploadBatchSize,
        "uploadIntervalSeconds" to row.uploadIntervalSeconds,
    )

    private fun intValue(value: Any?): Int? = when (value) {
        is Number -> value.toInt()
        is String -> value.trim().toIntOrNull()
        else -> null
    }

    companion object {
        const val SETTINGS_ID = 1L
        const val MIN_BATCH = 1
        const val MAX_BATCH = 200
        const val MIN_INTERVAL = 30
        const val MAX_INTERVAL = 86_400
    }
}
