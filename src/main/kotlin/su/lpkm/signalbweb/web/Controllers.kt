package su.lpkm.signalbweb.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import su.lpkm.signalbweb.config.SignalbProperties
import su.lpkm.signalbweb.config.TelegramProperties
import su.lpkm.signalbweb.domain.Administrator
import su.lpkm.signalbweb.domain.Metric
import su.lpkm.signalbweb.security.SessionService
import su.lpkm.signalbweb.security.SuperAdminService
import su.lpkm.signalbweb.service.DashboardService
import su.lpkm.signalbweb.service.DeviceUploadService
import su.lpkm.signalbweb.service.DirectoryService
import su.lpkm.signalbweb.service.FleetService
import su.lpkm.signalbweb.service.TelemetryService

@RestController
class PublicController(
    private val properties: SignalbProperties,
    private val telegram: TelegramProperties,
) {
    @GetMapping("/api/public/config")
    fun config() = mapOf(
        "name" to "SignalB",
        "publicUrl" to properties.publicUrl,
        "devLogin" to properties.devLogin,
        "telegramBot" to telegram.botUsername.trim().removePrefix("@"),
        "metrics" to Metric.entries.map { mapOf("key" to it.key, "title" to it.title, "unit" to it.unit) },
        "catalog" to su.lpkm.signalbweb.domain.VehicleCatalog.makesDto(),
    )
}

@RestController
class AuthController(
    private val sessions: SessionService,
) {
    @PostMapping("/api/auth/login")
    fun login(@RequestBody body: Map<String, String?>, response: HttpServletResponse): Map<String, Any?> {
        val loginName = body["login"].orEmpty()
        val password = body["password"].orEmpty()
        val admin = if (loginName.isNotBlank() || password.isNotBlank()) {
            sessions.loginWithPassword(loginName, password)
        } else {
            sessions.loginWithDevCode(body["code"].orEmpty())
        }
        sessions.writeCookie(response, admin)
        return me(admin)
    }

    @PostMapping("/api/auth/register")
    fun register(@RequestBody body: Map<String, String?>, response: HttpServletResponse): Map<String, Any?> {
        val admin = sessions.register(
            body["code"].orEmpty(),
            body["name"].orEmpty(),
            body["login"].orEmpty(),
            body["password"].orEmpty(),
            body["passwordAgain"].orEmpty(),
        )
        sessions.writeCookie(response, admin)
        return me(admin)
    }

    @PostMapping("/api/auth/recover")
    fun recover(@RequestBody body: Map<String, String?>, response: HttpServletResponse): Map<String, Any?> {
        val admin = sessions.recover(
            body["code"].orEmpty(),
            body["password"].orEmpty(),
            body["passwordAgain"].orEmpty(),
        )
        sessions.writeCookie(response, admin)
        return me(admin)
    }

    @PostMapping("/api/auth/logout")
    fun logout(response: HttpServletResponse): Map<String, Boolean> {
        sessions.clearCookie(response)
        return mapOf("ok" to true)
    }

    @GetMapping("/api/auth/me")
    fun current(request: HttpServletRequest): Map<String, Any?> = me(admin(request))

    private fun me(admin: Administrator) = mapOf(
        "id" to admin.id,
        "displayName" to admin.displayName,
        "username" to admin.telegramUsername,
        "login" to admin.loginName,
    )
}

@RestController
class SuperController(
    private val superAdmin: SuperAdminService,
    private val upload: DeviceUploadService,
) {
    @PostMapping("/api/super/login")
    fun login(@RequestBody body: Map<String, String?>, response: HttpServletResponse): Map<String, Boolean> {
        superAdmin.login(body["login"].orEmpty(), body["password"].orEmpty(), response)
        return mapOf("ok" to true)
    }

    @PostMapping("/api/super/logout")
    fun logout(response: HttpServletResponse): Map<String, Boolean> {
        superAdmin.logout(response)
        return mapOf("ok" to true)
    }

    @GetMapping("/api/super/codes")
    fun codes() = superAdmin.list()

    @GetMapping("/api/super/overview")
    fun overview() = superAdmin.overview()

    @GetMapping("/api/super/device-upload")
    fun deviceUpload() = upload.snapshot()

    @PutMapping("/api/super/device-upload")
    fun updateDeviceUpload(@RequestBody body: Map<String, Any?>) =
        upload.update(body["uploadBatchSize"], body["uploadIntervalSeconds"])

    @PostMapping("/api/super/codes")
    fun create() = superAdmin.create()

    @DeleteMapping("/api/super/codes/unused")
    fun revokeUnused(): Map<String, Any?> {
        return mapOf("ok" to true, "deleted" to superAdmin.revokeUnused())
    }

    @DeleteMapping("/api/super/codes/{id}")
    fun revoke(@PathVariable id: Long): Map<String, Boolean> {
        superAdmin.revoke(id)
        return mapOf("ok" to true)
    }

    @PutMapping("/api/super/administrators/{id}")
    fun updateAdmin(@PathVariable id: Long, @RequestBody body: Map<String, String?>) =
        superAdmin.updateAdministrator(id, body["displayName"].orEmpty(), body["login"].orEmpty())

    @DeleteMapping("/api/super/administrators/{id}")
    fun deleteAdmin(@PathVariable id: Long): Map<String, Boolean> {
        superAdmin.deleteAdministrator(id)
        return mapOf("ok" to true)
    }

    @PutMapping("/api/super/organizations/{id}")
    fun updateOrg(@PathVariable id: Long, @RequestBody body: Map<String, String?>) =
        superAdmin.updateOrganization(id, body["name"].orEmpty())

    @DeleteMapping("/api/super/organizations/{id}")
    fun deleteOrg(@PathVariable id: Long): Map<String, Boolean> {
        superAdmin.deleteOrganization(id)
        return mapOf("ok" to true)
    }

    @PutMapping("/api/super/vehicles/{id}")
    fun updateVehicle(@PathVariable id: Long, @RequestBody body: Map<String, Any?>) =
        superAdmin.updateVehicle(
            id,
            body["brand"]?.toString().orEmpty(),
            body["model"]?.toString().orEmpty(),
            body["plate"]?.toString().orEmpty(),
            body["autoLogin"]?.toString().orEmpty(),
        )

    @DeleteMapping("/api/super/vehicles/{id}")
    fun deleteVehicle(@PathVariable id: Long): Map<String, Boolean> {
        superAdmin.deleteVehicle(id)
        return mapOf("ok" to true)
    }
}

@RestController
class CatalogController(
    private val directory: DirectoryService,
    private val fleet: FleetService,
    private val dashboards: DashboardService,
) {
    @GetMapping("/api/catalog/vehicles")
    fun catalogVehicles(request: HttpServletRequest): List<Map<String, Any?>> {
        admin(request)
        return su.lpkm.signalbweb.domain.VehicleCatalog.makesDto()
    }

    @GetMapping("/api/catalog/parameters")
    fun catalogParameters(
        request: HttpServletRequest,
        @RequestParam brand: String,
        @RequestParam model: String,
    ): List<Map<String, Any?>> {
        admin(request)
        return su.lpkm.signalbweb.domain.VehicleCatalog.paramsDto(brand, model)
    }

    @GetMapping("/api/organizations")
    fun organizations(request: HttpServletRequest) = directory.organizationsOf(admin(request))

    @PostMapping("/api/organizations")
    fun createOrganization(request: HttpServletRequest, @RequestBody body: Map<String, String?>) =
        directory.createOrganization(admin(request), body["name"].orEmpty())

    @PutMapping("/api/organizations/{id}")
    fun updateOrganization(request: HttpServletRequest, @PathVariable id: Long, @RequestBody body: Map<String, String?>) =
        directory.updateOrganization(admin(request), id, body["name"].orEmpty())

    @DeleteMapping("/api/organizations/{id}")
    fun deleteOrganization(request: HttpServletRequest, @PathVariable id: Long): Map<String, Boolean> {
        directory.deleteOrganization(admin(request), id)
        return mapOf("ok" to true)
    }

    @PostMapping("/api/organizations/{id}/admins")
    fun addAdmin(
        request: HttpServletRequest,
        @PathVariable id: Long,
        @RequestBody body: Map<String, String?>,
    ) = directory.addAdministrator(admin(request), id, body["login"].orEmpty())

    @DeleteMapping("/api/organizations/{id}/admins/{adminId}")
    fun removeAdmin(
        request: HttpServletRequest,
        @PathVariable id: Long,
        @PathVariable adminId: Long,
    ) = directory.removeAdministrator(admin(request), id, adminId)

    @PostMapping("/api/organizations/{id}/owner")
    fun transferOwner(
        request: HttpServletRequest,
        @PathVariable id: Long,
        @RequestBody body: Map<String, String?>,
    ) = directory.transferOwnership(admin(request), id, body["login"].orEmpty())

    @GetMapping("/api/organizations/{id}/dashboards")
    fun dashboards(request: HttpServletRequest, @PathVariable id: Long) =
        dashboards.list(admin(request), id)

    @PostMapping("/api/organizations/{id}/dashboards")
    fun createDashboard(request: HttpServletRequest, @PathVariable id: Long, @RequestBody body: Map<String, Any?>) =
        dashboards.create(admin(request), id, body.str("name"))

    @GetMapping("/api/dashboards/{id}")
    fun dashboard(request: HttpServletRequest, @PathVariable id: Long) =
        dashboards.get(admin(request), id)

    @PutMapping("/api/dashboards/{id}")
    fun updateDashboard(request: HttpServletRequest, @PathVariable id: Long, @RequestBody body: Map<String, Any?>): Map<String, Any?> {
        val widgets = when (val raw = body["widgets"]) {
            null -> null
            is List<*> -> raw.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                item as? Map<String, Any?>
            }
            else -> throw ApiException(400, "Некорректный список блоков")
        }
        val name = body["name"]?.toString()
        return dashboards.update(admin(request), id, name, widgets)
    }

    @DeleteMapping("/api/dashboards/{id}")
    fun deleteDashboard(request: HttpServletRequest, @PathVariable id: Long): Map<String, Boolean> {
        dashboards.delete(admin(request), id)
        return mapOf("ok" to true)
    }

    @GetMapping("/api/vehicles")
    fun vehicles(request: HttpServletRequest, @RequestParam organizationId: Long) =
        fleet.vehiclesOf(admin(request), organizationId)

    @PostMapping("/api/vehicles")
    fun createVehicle(request: HttpServletRequest, @RequestBody body: Map<String, Any?>) =
        fleet.createVehicle(
            admin(request),
            body.long("organizationId"),
            body.str("brand"),
            body.str("model"),
            body.str("plate"),
            body.str("autoLogin"),
            body.stringList("params"),
        )

    @PutMapping("/api/vehicles/{id}")
    fun updateVehicle(request: HttpServletRequest, @PathVariable id: Long, @RequestBody body: Map<String, Any?>) =
        fleet.updateVehicle(
            admin(request),
            id,
            body.str("brand"),
            body.str("model"),
            body.str("plate"),
            body.str("autoLogin"),
            body.stringList("params"),
        )

    @DeleteMapping("/api/vehicles/{id}")
    fun deleteVehicle(request: HttpServletRequest, @PathVariable id: Long): Map<String, Boolean> {
        fleet.deleteVehicle(admin(request), id)
        return mapOf("ok" to true)
    }

    @GetMapping("/api/vehicles/{id}/latest")
    fun latest(request: HttpServletRequest, @PathVariable id: Long) = fleet.latest(admin(request), id)

    @GetMapping("/api/vehicles/{id}/series")
    fun series(
        request: HttpServletRequest,
        @PathVariable id: Long,
        @RequestParam metric: String,
        @RequestParam(required = false) from: String?,
        @RequestParam(required = false) to: String?,
    ) = fleet.series(admin(request), id, metric, from, to)

    @GetMapping("/api/vehicles/{id}/track")
    fun track(
        request: HttpServletRequest,
        @PathVariable id: Long,
        @RequestParam(required = false) from: String?,
        @RequestParam(required = false) to: String?,
    ) = fleet.track(admin(request), id, from, to)

    @GetMapping("/api/vehicles/{id}/rules")
    fun rules(request: HttpServletRequest, @PathVariable id: Long) = fleet.rulesOf(admin(request), id)

    @PostMapping("/api/vehicles/{id}/rules")
    fun saveRule(request: HttpServletRequest, @PathVariable id: Long, @RequestBody body: Map<String, Any?>) =
        fleet.saveRule(
            admin(request),
            id,
            body.str("metric"),
            body.double("threshold"),
            body.boolOrNull("enabled") ?: true,
        )

    @DeleteMapping("/api/rules/{id}")
    fun deleteRule(request: HttpServletRequest, @PathVariable id: Long): Map<String, Boolean> {
        fleet.deleteRule(admin(request), id)
        return mapOf("ok" to true)
    }

    @GetMapping("/api/alerts")
    fun alerts(
        request: HttpServletRequest,
        @RequestParam organizationId: Long,
        @RequestParam(required = false) from: String?,
        @RequestParam(required = false) to: String?,
    ) = fleet.alertsOf(admin(request), organizationId, from, to)

    @GetMapping("/api/vehicles/{id}/alerts")
    fun vehicleAlerts(
        request: HttpServletRequest,
        @PathVariable id: Long,
        @RequestParam(required = false) from: String?,
        @RequestParam(required = false) to: String?,
    ) = fleet.vehicleAlerts(admin(request), id, from, to)
}

@RestController
class DeviceController(
    private val sessions: SessionService,
    private val fleet: FleetService,
    private val telemetry: TelemetryService,
) {
    @PostMapping("/api/device/auth")
    fun auth(@RequestBody body: Map<String, String?>): Map<String, Any?> {
        val admin = sessions.loginWithPassword(body["login"].orEmpty(), body["password"].orEmpty())
        return mapOf(
            "token" to sessions.issueDeviceToken(admin),
            "displayName" to admin.displayName,
            "login" to admin.loginName,
        )
    }

    @GetMapping("/api/device/vehicles/by-login/{autoLogin}")
    fun byLogin(request: HttpServletRequest, @PathVariable autoLogin: String) =
        fleet.vehicleDtoByAutoLogin(deviceAdmin(request), autoLogin)

    @GetMapping("/api/device/vehicles/{id}")
    fun vehicle(request: HttpServletRequest, @PathVariable id: Long) =
        fleet.vehicleDtoForDevice(deviceAdmin(request), id)

    @PostMapping("/api/device/telemetry")
    fun telemetry(request: HttpServletRequest, @RequestBody body: Map<String, Any?>) =
        telemetry.ingest(deviceAdmin(request), body)

    @PostMapping("/api/device/status")
    fun status(request: HttpServletRequest, @RequestBody body: Map<String, Any?>) =
        telemetry.status(deviceAdmin(request), body)
}

private fun admin(request: HttpServletRequest): Administrator =
    request.getAttribute(SessionService.ADMIN_ATTR) as? Administrator
        ?: throw ApiException(401, "Нужно войти")

private fun deviceAdmin(request: HttpServletRequest): Administrator = admin(request)

private fun Map<String, Any?>.str(key: String): String = this[key]?.toString()?.trim().orEmpty()

private fun Map<String, Any?>.stringList(key: String): List<String>? {
    val value = this[key] ?: return null
    return when (value) {
        is List<*> -> value.mapNotNull { it?.toString()?.trim() }.filter { it.isNotEmpty() }
        is String -> value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        else -> null
    }
}

private fun Map<String, Any?>.long(key: String): Long =
    longOrNull(key) ?: throw ApiException(400, "Укажите $key")

private fun Map<String, Any?>.longOrNull(key: String): Long? = when (val value = this[key]) {
    null -> null
    is Number -> value.toLong()
    is String -> value.trim().toLongOrNull()
    else -> null
}

private fun Map<String, Any?>.double(key: String): Double = when (val value = this[key]) {
    is Number -> value.toDouble()
    is String -> value.trim().replace(',', '.').toDoubleOrNull()
    else -> null
} ?: throw ApiException(400, "Укажите $key")

private fun Map<String, Any?>.boolOrNull(key: String): Boolean? = when (val value = this[key]) {
    null -> null
    is Boolean -> value
    is String -> when (value.trim().lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }
    else -> null
}
