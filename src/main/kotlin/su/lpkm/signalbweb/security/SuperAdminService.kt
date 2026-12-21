package su.lpkm.signalbweb.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseCookie
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import su.lpkm.signalbweb.config.SignalbProperties
import su.lpkm.signalbweb.domain.Administrator
import su.lpkm.signalbweb.domain.Organization
import su.lpkm.signalbweb.domain.RegistrationCode
import su.lpkm.signalbweb.domain.Vehicle
import su.lpkm.signalbweb.repo.AdministratorRepository
import su.lpkm.signalbweb.repo.AlertEventRepository
import su.lpkm.signalbweb.repo.OrganizationRepository
import su.lpkm.signalbweb.repo.RegistrationCodeRepository
import su.lpkm.signalbweb.repo.VehicleRepository
import su.lpkm.signalbweb.service.DashboardService
import su.lpkm.signalbweb.service.FleetService
import su.lpkm.signalbweb.web.ApiException
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Service
class SuperAdminService(
    private val properties: SignalbProperties,
    private val codes: RegistrationCodeRepository,
    private val administrators: AdministratorRepository,
    private val organizations: OrganizationRepository,
    private val vehicles: VehicleRepository,
    private val alerts: AlertEventRepository,
    private val fleet: FleetService,
    private val dashboards: DashboardService,
    private val sessions: SessionService,
) {
    private val random = SecureRandom()

    fun login(login: String, password: String, response: HttpServletResponse) {
        if (properties.superLogin.isBlank() || properties.superPassword.isBlank()) {
            throw ApiException(503, "Суперадмин не задан: SIGNALB_SUPER_LOGIN и SIGNALB_SUPER_PASSWORD в .env")
        }
        if (!same(login.trim(), properties.superLogin) || !same(password, properties.superPassword)) {
            throw ApiException(401, "Неверный логин или пароль")
        }
        val expires = Instant.now().plus(Duration.ofDays(14)).epochSecond
        val payload = "super.$expires"
        val cookie = ResponseCookie.from(COOKIE, "$payload.${sign(payload)}")
            .httpOnly(true)
            .path("/")
            .maxAge(Duration.ofDays(14))
            .sameSite("Lax")
            .build()
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString())
    }

    fun logout(response: HttpServletResponse) {
        val cookie = ResponseCookie.from(COOKIE, "")
            .httpOnly(true)
            .path("/")
            .maxAge(0)
            .sameSite("Lax")
            .build()
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString())
    }

    fun authorized(request: HttpServletRequest): Boolean {
        val raw = request.cookies?.firstOrNull { it.name == COOKIE }?.value ?: return false
        val parts = raw.split('.')
        if (parts.size != 3 || parts[0] != "super") return false
        val payload = "${parts[0]}.${parts[1]}"
        if (!constantEquals(sign(payload), parts[2])) return false
        val expires = parts[1].toLongOrNull() ?: return false
        return Instant.now().epochSecond <= expires
    }

    @Transactional(readOnly = true)
    fun list(): List<Map<String, Any?>> = codes.findAllByOrderByCreatedAtDesc().map { code ->
        mapOf(
            "id" to code.id,
            "code" to code.code,
            "createdAt" to code.createdAt.toString(),
            "used" to code.used,
            "usedAt" to code.usedAt?.toString(),
            "administratorName" to code.administrator?.displayName,
        )
    }

    @Transactional(readOnly = true)
    fun overview(): Map<String, Any?> {
        val organizationList = organizations.findAll().sortedBy { it.name.lowercase() }
        val adminOrganizations = linkedMapOf<Long, MutableList<String>>()
        for (organization in organizationList) {
            organization.admins.forEach { admin ->
                adminOrganizations.getOrPut(admin.id) { mutableListOf() }.add(organization.name)
            }
        }
        return mapOf(
            "administrators" to administrators.findAll()
                .sortedWith(compareBy({ it.loginName ?: it.telegramUsername ?: "" }, { it.displayName.lowercase() }))
                .map { administratorDto(it, adminOrganizations[it.id].orEmpty()) },
            "organizations" to organizationList.map { organizationDto(it) },
            "vehicles" to vehicles.findAll().sortedBy { it.plate }.map { vehicleDto(it) },
            "alerts" to alerts.findTop100ByOrderByHappenedAtDesc().map { event ->
                mapOf(
                    "id" to event.id,
                    "happenedAt" to event.happenedAt.toString(),
                    "organization" to event.vehicle.organization.name,
                    "plate" to event.vehicle.plate,
                    "metric" to su.lpkm.signalbweb.domain.metricTitle(event.metric),
                    "value" to event.measuredValue,
                    "threshold" to event.threshold,
                )
            },
        )
    }

    @Transactional
    fun create(): Map<String, Any?> {
        val code = uniqueCode()
        val saved = codes.save(RegistrationCode(code = code))
        return mapOf(
            "id" to saved.id,
            "code" to saved.code,
            "createdAt" to saved.createdAt.toString(),
            "used" to false,
        )
    }

    @Transactional
    fun revoke(id: Long) {
        val code = codes.findById(id).orElseThrow { ApiException(404, "Код не найден") }
        if (code.used) throw ApiException(409, "Код уже использован")
        codes.delete(code)
    }

    @Transactional
    fun revokeUnused(): Int {
        val unused = codes.findAllByUsedFalse()
        codes.deleteAll(unused)
        return unused.size
    }

    @Transactional
    fun updateAdministrator(id: Long, displayName: String, login: String): Map<String, Any?> {
        val admin = administrators.findById(id).orElseThrow { ApiException(404, "Администратор не найден") }
        if (displayName.isNotBlank()) admin.displayName = displayName.trim()
        if (login.isNotBlank()) {
            val normalized = sessions.normalizeLogin(login)
            val other = administrators.findByLoginNameIgnoreCase(normalized)
            if (other != null && other.id != admin.id) throw ApiException(409, "Такой логин уже занят")
            admin.loginName = normalized
        }
        return administratorDto(admin, emptyList())
    }

    @Transactional
    fun deleteAdministrator(id: Long) {
        val admin = administrators.findById(id).orElseThrow { ApiException(404, "Администратор не найден") }
        organizations.findAll().forEach { organization ->
            organization.admins.removeIf { it.id == admin.id }
            if (organization.owner?.id == admin.id) {
                organization.owner = organization.admins.firstOrNull()
            }
        }
        administrators.delete(admin)
    }

    @Transactional
    fun updateOrganization(id: Long, name: String): Map<String, Any?> {
        val organization = organizations.findById(id).orElseThrow { ApiException(404, "Организация не найдена") }
        if (name.isBlank()) throw ApiException(400, "Укажите название организации")
        organization.name = name.trim()
        return organizationDto(organization)
    }

    @Transactional
    fun deleteOrganization(id: Long) {
        val organization = organizations.findById(id).orElseThrow { ApiException(404, "Организация не найдена") }
        dashboards.deleteByOrganization(id)
        vehicles.findByOrganizationId(id).forEach { fleet.deleteVehicleInternal(it) }
        organization.admins.clear()
        organizations.saveAndFlush(organization)
        organizations.delete(organization)
    }

    @Transactional
    fun updateVehicle(id: Long, brand: String, model: String, plate: String, autoLogin: String): Map<String, Any?> {
        val vehicle = vehicles.findById(id).orElseThrow { ApiException(404, "Автомобиль не найден") }
        fleet.applyVehicleFields(vehicle, brand, model, plate, autoLogin, null)
        return vehicleDto(vehicle)
    }

    @Transactional
    fun deleteVehicle(id: Long) {
        val vehicle = vehicles.findById(id).orElseThrow { ApiException(404, "Автомобиль не найден") }
        fleet.deleteVehicleInternal(vehicle)
    }

    private fun administratorDto(admin: Administrator, organizationNames: List<String>) = mapOf(
        "id" to admin.id,
        "login" to admin.loginName,
        "displayName" to admin.displayName,
        "telegramUsername" to admin.telegramUsername,
        "createdAt" to admin.createdAt.toString(),
        "organizations" to organizationNames,
    )

    private fun organizationDto(organization: Organization) = mapOf(
        "id" to organization.id,
        "name" to organization.name,
        "createdAt" to organization.createdAt.toString(),
        "owner" to (organization.owner?.loginName ?: organization.owner?.displayName),
        "admins" to organization.admins.map { it.loginName ?: it.telegramUsername ?: it.displayName },
        "vehicles" to vehicles.findByOrganizationId(organization.id).size,
    )

    private fun vehicleDto(vehicle: Vehicle) = mapOf(
        "id" to vehicle.id,
        "organization" to vehicle.organization.name,
        "brand" to vehicle.brand,
        "model" to su.lpkm.signalbweb.domain.VehicleCatalog.displayModel(vehicle.brand, vehicle.model),
        "plate" to vehicle.plate,
        "autoLogin" to vehicle.autoLogin,
        "obdAvailable" to vehicle.obdAvailable,
        "lastSeenAt" to vehicle.lastSeenAt?.toString(),
        "latitude" to vehicle.lastLatitude,
        "longitude" to vehicle.lastLongitude,
    )

    private fun uniqueCode(): String {
        repeat(8) {
            val code = buildString {
                repeat(10) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
            }
            if (codes.findByCode(code) == null) return code
        }
        throw ApiException(500, "Не удалось подобрать код")
    }

    private fun sign(payload: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(properties.sessionSecret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return HexFormat.of().formatHex(mac.doFinal(payload.toByteArray(Charsets.UTF_8)))
    }

    private fun same(left: String, right: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        return MessageDigest.isEqual(
            digest.digest(left.toByteArray(Charsets.UTF_8)),
            digest.digest(right.toByteArray(Charsets.UTF_8)),
        )
    }

    private fun constantEquals(left: String, right: String): Boolean {
        if (left.length != right.length) return false
        var diff = 0
        for (i in left.indices) diff = diff or (left[i].code xor right[i].code)
        return diff == 0
    }

    companion object {
        const val COOKIE = "signalb_super"
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }
}
