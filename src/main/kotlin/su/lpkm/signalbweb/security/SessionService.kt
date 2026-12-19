package su.lpkm.signalbweb.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseCookie
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import su.lpkm.signalbweb.config.SignalbProperties
import su.lpkm.signalbweb.domain.Administrator
import su.lpkm.signalbweb.domain.RegistrationCode
import su.lpkm.signalbweb.repo.AdministratorRepository
import su.lpkm.signalbweb.repo.RecoveryCodeRepository
import su.lpkm.signalbweb.repo.RegistrationCodeRepository
import su.lpkm.signalbweb.web.ApiException
import java.time.Duration
import java.time.Instant
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Service
class SessionService(
    private val properties: SignalbProperties,
    private val administrators: AdministratorRepository,
    private val registrationCodes: RegistrationCodeRepository,
    private val recoveryCodes: RecoveryCodeRepository,
) {
    @Transactional(readOnly = true)
    fun loginWithPassword(rawLogin: String, rawPassword: String): Administrator {
        val login = rawLogin.trim()
        val password = rawPassword
        if (login.isEmpty() || password.isEmpty()) throw ApiException(400, "Введите логин и пароль")
        val administrator = administrators.findByLoginNameIgnoreCase(normalizeLogin(login))
            ?: throw ApiException(401, "Неверный логин или пароль")
        if (administrator.passwordHash.isNullOrBlank()) {
            throw ApiException(401, "У этой учётной записи нет пароля. Зарегистрируйтесь по коду.")
        }
        if (!PasswordHasher.matches(password, administrator.passwordHash)) {
            throw ApiException(401, "Неверный логин или пароль")
        }
        administrator.displayName
        administrator.telegramUsername
        return administrator
    }

    @Transactional
    fun loginWithDevCode(rawCode: String): Administrator {
        val code = rawCode.trim()
        if (code.isEmpty()) throw ApiException(400, "Введите код")
        if (properties.devLogin && code == properties.devLoginCode) {
            return localAdministrator()
        }
        throw ApiException(401, "Код не найден")
    }

    @Transactional
    fun register(
        rawCode: String,
        displayName: String,
        rawLogin: String,
        password: String,
        passwordAgain: String,
    ): Administrator {
        val code = rawCode.trim()
        if (code.isEmpty()) throw ApiException(400, "Введите код регистрации")
        val registration = registrationCodes.findByCode(code)
            ?: throw ApiException(401, "Код регистрации не найден")
        return redeem(registration, displayName, rawLogin, password, passwordAgain)
    }

    @Transactional
    fun recover(rawCode: String, password: String, passwordAgain: String): Administrator {
        val code = rawCode.trim()
        if (code.isEmpty()) throw ApiException(400, "Введите код восстановления")
        val recovery = recoveryCodes.findByCode(code) ?: throw ApiException(401, "Код восстановления не найден")
        if (recovery.used || Instant.now().isAfter(recovery.expiresAt)) {
            throw ApiException(401, "Код уже использован или истёк. Запросите новый у бота командой /start")
        }
        if (password.length !in 8..128) throw ApiException(400, "Пароль должен быть от 8 до 128 символов")
        if (password != passwordAgain) throw ApiException(400, "Пароли не совпадают")
        val admin = recovery.administrator
        admin.passwordHash = PasswordHasher.hash(password)
        recovery.used = true
        administrators.save(admin)
        return admin
    }

    private fun redeem(
        registration: RegistrationCode,
        displayName: String,
        rawLogin: String,
        password: String,
        passwordAgain: String,
    ): Administrator {
        if (registration.used) throw ApiException(401, "Код уже использован")
        val name = displayName.trim()
        if (name.isBlank()) throw ApiException(400, "Укажите имя")
        val login = normalizeLogin(rawLogin)
        if (password.length !in 8..128) throw ApiException(400, "Пароль должен быть от 8 до 128 символов")
        if (password != passwordAgain) throw ApiException(400, "Пароли не совпадают")
        if (administrators.findByLoginNameIgnoreCase(login) != null) {
            throw ApiException(409, "Такой логин уже занят")
        }
        val telegramId = registration.telegramId
        if (telegramId != null && administrators.findByTelegramId(telegramId)?.loginName != null) {
            throw ApiException(409, "Этот Telegram уже зарегистрирован. Восстановите пароль командой /start")
        }
        val existing = telegramId?.let { administrators.findByTelegramId(it) }
        val admin = if (existing != null && existing.loginName.isNullOrBlank()) {
            existing.displayName = name
            existing.loginName = login
            existing.passwordHash = PasswordHasher.hash(password)
            if (!registration.telegramUsername.isNullOrBlank()) {
                existing.telegramUsername = registration.telegramUsername
            }
            administrators.save(existing)
        } else {
            administrators.save(
                Administrator(
                    telegramId = telegramId,
                    telegramUsername = registration.telegramUsername,
                    displayName = name,
                    loginName = login,
                    passwordHash = PasswordHasher.hash(password),
                ),
            )
        }
        registration.used = true
        registration.usedAt = Instant.now()
        registration.administrator = admin
        return admin
    }

    fun normalizeLogin(raw: String): String {
        val login = raw.trim().lowercase()
        if (!login.matches(LOGIN_PATTERN)) {
            throw ApiException(400, "Логин: от 3 до 32 символов, буквы, цифры, точка, _ или -")
        }
        return login
    }

    @Transactional
    fun localAdministrator(): Administrator {
        val existing = administrators.findByLoginNameIgnoreCase(LOCAL_LOGIN)
        if (existing != null) return existing
        return administrators.save(
            Administrator(
                loginName = LOCAL_LOGIN,
                displayName = "Локальный администратор",
                passwordHash = PasswordHasher.hash(properties.devLoginCode),
            ),
        )
    }

    fun writeCookie(response: HttpServletResponse, administrator: Administrator) {
        val expires = Instant.now().plus(Duration.ofDays(14)).epochSecond
        val payload = "${administrator.id}.$expires"
        val cookie = ResponseCookie.from(COOKIE, "$payload.${sign(payload)}")
            .httpOnly(true)
            .path("/")
            .maxAge(Duration.ofDays(14))
            .sameSite("Lax")
            .build()
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString())
    }

    fun clearCookie(response: HttpServletResponse) {
        val cookie = ResponseCookie.from(COOKIE, "")
            .httpOnly(true)
            .path("/")
            .maxAge(0)
            .sameSite("Lax")
            .build()
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString())
    }

    @Transactional(readOnly = true)
    fun administrator(request: HttpServletRequest): Administrator? {
        val raw = request.cookies?.firstOrNull { it.name == COOKIE }?.value ?: return null
        return administratorFromToken(raw)
    }

    fun issueDeviceToken(administrator: Administrator): String {
        val expires = Instant.now().plus(Duration.ofDays(30)).epochSecond
        val payload = "${administrator.id}.$expires"
        return "$payload.${sign(payload)}"
    }

    @Transactional(readOnly = true)
    fun administratorFromToken(raw: String): Administrator? {
        val parts = raw.split('.')
        if (parts.size != 3) return null
        val payload = "${parts[0]}.${parts[1]}"
        if (!constantEquals(sign(payload), parts[2])) return null
        val expires = parts[1].toLongOrNull() ?: return null
        if (Instant.now().epochSecond > expires) return null
        val id = parts[0].toLongOrNull() ?: return null
        return administrators.findById(id).orElse(null)
    }

    private fun sign(payload: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(properties.sessionSecret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return HexFormat.of().formatHex(mac.doFinal(payload.toByteArray(Charsets.UTF_8)))
    }

    private fun constantEquals(left: String, right: String): Boolean {
        if (left.length != right.length) return false
        var diff = 0
        for (i in left.indices) diff = diff or (left[i].code xor right[i].code)
        return diff == 0
    }

    companion object {
        const val COOKIE = "signalb_session"
        const val ADMIN_ATTR = "signalb.admin"
        private const val LOCAL_LOGIN = "local"
        private val LOGIN_PATTERN = Regex("^[\\p{L}\\p{N}._-]{3,32}$")
    }
}
