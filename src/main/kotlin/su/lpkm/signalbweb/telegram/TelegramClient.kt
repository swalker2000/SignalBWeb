package su.lpkm.signalbweb.telegram

import org.slf4j.LoggerFactory
import org.springframework.core.ParameterizedTypeReference
import org.springframework.http.MediaType
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.stereotype.Service
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import su.lpkm.signalbweb.config.TelegramProperties
import su.lpkm.signalbweb.domain.TelegramContact
import su.lpkm.signalbweb.repo.TelegramContactRepository
import java.time.Instant

@Service
class TelegramClient(
    private val properties: TelegramProperties,
    private val contacts: TelegramContactRepository,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val http = RestClient.builder()
        .baseUrl(properties.apiBase.trimEnd('/'))
        .requestFactory(SimpleClientHttpRequestFactory().apply {
            setConnectTimeout(10_000)
            setReadTimeout(70_000)
        })
        .build()
    private val mapType = object : ParameterizedTypeReference<Map<String, Any?>>() {}

    fun enabled(): Boolean = properties.enabled && properties.botToken.isNotBlank()

    fun getUpdates(offset: Long): Map<String, Any?>? {
        if (!enabled()) return null
        return http.get()
            .uri("/bot${properties.botToken}/getUpdates?timeout=25&offset={offset}", offset)
            .retrieve()
            .body(mapType)
    }

    fun sendMessage(chatId: Long, text: String) {
        if (!enabled()) return
        http.post()
            .uri("/bot${properties.botToken}/sendMessage")
            .contentType(MediaType.APPLICATION_JSON)
            .body(mapOf("chat_id" to chatId, "text" to text))
            .retrieve()
            .toBodilessEntity()
    }

    fun remember(telegramId: Long, username: String?, displayName: String) {
        val normalized = username?.trim()?.removePrefix("@")?.ifBlank { null }
        val existing = contacts.findById(telegramId).orElse(null)
        if (existing == null) {
            contacts.save(
                TelegramContact(
                    telegramId = telegramId,
                    username = normalized,
                    displayName = displayName,
                ),
            )
        } else {
            if (!normalized.isNullOrBlank()) existing.username = normalized
            if (displayName.isNotBlank()) existing.displayName = displayName
            existing.updatedAt = Instant.now()
            contacts.save(existing)
        }
    }

    fun resolveUsername(raw: String): Long? {
        val username = raw.trim().removePrefix("@")
        if (username.isBlank()) return null
        contacts.findFirstByUsernameIgnoreCase(username)?.let { return it.telegramId }
        if (!enabled()) return null
        return try {
            val body = http.get()
                .uri("/bot${properties.botToken}/getChat?chat_id={chat}", "@$username")
                .retrieve()
                .body(mapType)
                ?: return null
            @Suppress("UNCHECKED_CAST")
            val result = body["result"] as? Map<String, Any?> ?: return null
            val id = (result["id"] as? Number)?.toLong() ?: return null
            remember(id, result["username"]?.toString() ?: username, "")
            id
        } catch (error: RestClientResponseException) {
            log.info("Telegram не знает @{}: {}", username, error.statusCode.value())
            null
        }
    }
}
