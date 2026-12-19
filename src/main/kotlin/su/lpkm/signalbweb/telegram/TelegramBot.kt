package su.lpkm.signalbweb.telegram

import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import su.lpkm.signalbweb.config.SignalbProperties
import su.lpkm.signalbweb.domain.RecoveryCode
import su.lpkm.signalbweb.domain.RegistrationCode
import su.lpkm.signalbweb.repo.AdministratorRepository
import su.lpkm.signalbweb.repo.RecoveryCodeRepository
import su.lpkm.signalbweb.repo.RegistrationCodeRepository
import su.lpkm.signalbweb.security.SessionService
import java.security.SecureRandom
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.concurrent.thread

@Component
class SignalbBootstrap(
    private val properties: SignalbProperties,
    private val sessions: SessionService,
    private val telegram: TelegramBot,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) {
        if (properties.devLogin) {
            sessions.localAdministrator()
            log.info("Локальный вход включён. Код из SIGNALB_DEV_LOGIN_CODE, страница {}", properties.publicUrl)
        }
        telegram.start()
    }
}

@Component
class TelegramBot(
    private val properties: SignalbProperties,
    private val administrators: AdministratorRepository,
    private val registrationCodes: RegistrationCodeRepository,
    private val recoveryCodes: RecoveryCodeRepository,
    private val telegram: TelegramClient,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val random = SecureRandom()

    fun start() {
        if (!telegram.enabled()) {
            log.info("Telegram-бот выключен: пустой TELEGRAM_BOT_TOKEN")
            return
        }
        thread(name = "telegram-bot", isDaemon = true) {
            var offset = 0L
            log.info("Telegram-бот слушает обновления")
            while (!Thread.currentThread().isInterrupted) {
                try {
                    offset = poll(offset)
                } catch (error: Exception) {
                    log.warn("Telegram: {}", error.message)
                    Thread.sleep(3_000)
                }
            }
        }
    }

    @Transactional
    fun issueStartCode(telegramId: Long, username: String?, displayName: String): Pair<String, Boolean> {
        val normalizedName = username?.trim()?.removePrefix("@")?.ifBlank { null }
        val existing = administrators.findByTelegramId(telegramId)
        if (existing != null && !existing.loginName.isNullOrBlank()) {
            if (!normalizedName.isNullOrBlank()) existing.telegramUsername = normalizedName
            if (displayName.isNotBlank()) existing.displayName = displayName
            administrators.save(existing)
            val code = uniqueRecovery()
            recoveryCodes.save(
                RecoveryCode(
                    code = code,
                    administrator = existing,
                    expiresAt = Instant.now().plus(30, ChronoUnit.MINUTES),
                ),
            )
            return code to false
        }
        val code = uniqueRegistration()
        registrationCodes.save(
            RegistrationCode(
                code = code,
                telegramId = telegramId,
                telegramUsername = normalizedName,
            ),
        )
        return code to true
    }

    private fun poll(offset: Long): Long {
        val body = telegram.getUpdates(offset) ?: return offset
        @Suppress("UNCHECKED_CAST")
        val updates = body["result"] as? List<Map<String, Any?>> ?: return offset
        var next = offset
        for (update in updates) {
            val updateId = (update["update_id"] as? Number)?.toLong() ?: continue
            next = updateId + 1
            @Suppress("UNCHECKED_CAST")
            val message = update["message"] as? Map<String, Any?> ?: continue
            handle(message)
        }
        return next
    }

    private fun handle(message: Map<String, Any?>) {
        @Suppress("UNCHECKED_CAST")
        val from = message["from"] as? Map<String, Any?> ?: return
        @Suppress("UNCHECKED_CAST")
        val chat = message["chat"] as? Map<String, Any?> ?: return
        val chatId = (chat["id"] as? Number)?.toLong() ?: return
        val telegramId = (from["id"] as? Number)?.toLong() ?: return
        val username = from["username"]?.toString()
        val name = listOfNotNull(from["first_name"]?.toString(), from["last_name"]?.toString())
            .joinToString(" ")
            .trim()
        val text = message["text"]?.toString()?.trim().orEmpty()
        val command = text.substringBefore(' ').substringBefore('@').lowercase()
        telegram.remember(telegramId, username, name)
        val reply = when (command) {
            "/start" -> {
                val (code, registration) = issueStartCode(telegramId, username, name)
                if (registration) {
                    """
                    Код регистрации SignalB: $code
                    Откройте ${properties.publicUrl}/register.html и задайте уникальный логин и пароль.
                    Повторный /start пришлёт код восстановления пароля.
                    """.trimIndent()
                } else {
                    """
                    Код восстановления пароля (30 минут, один раз): $code
                    Страница: ${properties.publicUrl}/recover.html
                    """.trimIndent()
                }
            }
            else -> "Команда: /start — код регистрации или восстановления пароля."
        }
        telegram.sendMessage(chatId, reply)
    }

    private fun uniqueRegistration(): String {
        repeat(8) {
            val code = randomCode()
            if (registrationCodes.findByCode(code) == null) return code
        }
        error("Не удалось подобрать код регистрации")
    }

    private fun uniqueRecovery(): String {
        repeat(8) {
            val code = randomCode()
            if (recoveryCodes.findByCode(code) == null) return code
        }
        error("Не удалось подобрать код восстановления")
    }

    private fun randomCode(): String = buildString {
        repeat(10) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
    }

    companion object {
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }
}
