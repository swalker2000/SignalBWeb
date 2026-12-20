package su.lpkm.signalbweb.service

import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import su.lpkm.signalbweb.domain.Administrator
import su.lpkm.signalbweb.domain.Dashboard
import su.lpkm.signalbweb.domain.VehicleCatalog
import su.lpkm.signalbweb.repo.DashboardRepository
import su.lpkm.signalbweb.repo.VehicleRepository
import su.lpkm.signalbweb.web.ApiException
import tools.jackson.databind.ObjectMapper
import java.util.UUID

@Service
class DashboardService(
    private val directory: DirectoryService,
    private val fleet: FleetService,
    private val dashboards: DashboardRepository,
    private val vehicles: VehicleRepository,
    private val mapper: ObjectMapper,
) {
    @Transactional(readOnly = true)
    fun list(admin: Administrator, organizationId: Long): List<Map<String, Any?>> {
        directory.requireOrganization(admin, organizationId)
        return dashboards.findByOrganizationIdOrderByNameAsc(organizationId).map { summary(it) }
    }

    @Transactional(readOnly = true)
    fun get(admin: Administrator, dashboardId: Long): Map<String, Any?> =
        detail(requireDashboard(admin, dashboardId))

    @Transactional
    fun create(admin: Administrator, organizationId: Long, name: String): Map<String, Any?> {
        val organization = directory.requireOrganization(admin, organizationId)
        val nextName = uniqueName(organizationId, name, null)
        val dashboard = Dashboard(organization = organization, name = nextName)
        return try {
            detail(dashboards.saveAndFlush(dashboard))
        } catch (_: DataIntegrityViolationException) {
            throw ApiException(409, "Дашборд с таким названием уже есть в организации")
        }
    }

    @Transactional
    fun update(admin: Administrator, dashboardId: Long, name: String?, widgets: List<Map<String, Any?>>?): Map<String, Any?> {
        val dashboard = requireDashboard(admin, dashboardId)
        if (name != null) dashboard.name = uniqueName(dashboard.organization.id, name, dashboard.id)
        if (widgets != null) dashboard.widgetsJson = mapper.writeValueAsString(normalizeWidgets(dashboard, widgets))
        return try {
            detail(dashboards.saveAndFlush(dashboard))
        } catch (_: DataIntegrityViolationException) {
            throw ApiException(409, "Дашборд с таким названием уже есть в организации")
        }
    }

    @Transactional
    fun delete(admin: Administrator, dashboardId: Long) {
        dashboards.delete(requireDashboard(admin, dashboardId))
    }

    @Transactional
    fun deleteByOrganization(organizationId: Long) {
        dashboards.deleteByOrganizationId(organizationId)
    }

    @Transactional
    fun stripVehicle(vehicleId: Long) {
        val vehicle = vehicles.findById(vehicleId).orElse(null) ?: return
        dashboards.findByOrganizationIdOrderByNameAsc(vehicle.organization.id).forEach { dashboard ->
            val kept = readWidgets(dashboard).filter { widget ->
                widgetVehicleId(widget) != vehicleId
            }
            dashboard.widgetsJson = mapper.writeValueAsString(kept)
        }
    }

    private fun requireDashboard(admin: Administrator, dashboardId: Long): Dashboard {
        val dashboard = dashboards.findById(dashboardId).orElseThrow { ApiException(404, "Дашборд не найден") }
        directory.requireOrganization(admin, dashboard.organization.id)
        dashboard.organization.name
        return dashboard
    }

    private fun uniqueName(organizationId: Long, raw: String, currentId: Long?): String {
        val name = raw.trim()
        if (name.isBlank()) throw ApiException(400, "Укажите название дашборда")
        if (name.length > 80) throw ApiException(400, "Название дашборда слишком длинное")
        val existing = dashboards.findByOrganizationIdAndNameIgnoreCase(organizationId, name)
        if (existing != null && existing.id != currentId) {
            throw ApiException(409, "Дашборд с таким названием уже есть в организации")
        }
        return name
    }

    private fun normalizeWidgets(dashboard: Dashboard, widgets: List<Map<String, Any?>>): List<Map<String, Any?>> {
        if (widgets.size > 24) throw ApiException(400, "На дашборде слишком много блоков")
        return widgets.map { raw ->
            val type = raw["type"]?.toString()?.trim()?.lowercase().orEmpty()
            if (type != "chart" && type != "map") throw ApiException(400, "Неизвестный блок дашборда")
            val vehicleId = widgetVehicleId(raw) ?: throw ApiException(400, "Укажите автомобиль")
            val vehicle = fleet.requireVehicleInOrg(dashboard.organization.id, vehicleId)
            val item = linkedMapOf<String, Any?>(
                "id" to (raw["id"]?.toString()?.ifBlank { null } ?: UUID.randomUUID().toString()),
                "type" to type,
                "vehicleId" to vehicle.id,
            )
            if (type == "chart") {
                val metric = raw["metric"]?.toString()?.trim().orEmpty()
                val allowed = fleet.selectedKeys(vehicle).toSet()
                if (metric.isBlank() || metric !in allowed) throw ApiException(400, "Выберите показание автомобиля")
                val axis = raw["xAxis"]?.toString()?.trim()?.lowercase().orEmpty().ifBlank { "time" }
                if (axis != "time" && axis != "distance") throw ApiException(400, "Ось X: время или расстояние")
                item["metric"] = metric
                item["xAxis"] = axis
            }
            item
        }
    }

    private fun readWidgets(dashboard: Dashboard): List<Map<String, Any?>> {
        val node = mapper.readTree(dashboard.widgetsJson.ifBlank { "[]" })
        if (!node.isArray) return emptyList()
        val widgets = mutableListOf<Map<String, Any?>>()
        for (item in node) {
            @Suppress("UNCHECKED_CAST")
            widgets += mapper.convertValue(item, MutableMap::class.java) as Map<String, Any?>
        }
        return widgets
    }

    private fun widgetVehicleId(widget: Map<String, Any?>): Long? = when (val value = widget["vehicleId"]) {
        is Number -> value.toLong()
        is String -> value.trim().toLongOrNull()
        else -> null
    }

    private fun summary(dashboard: Dashboard) = mapOf(
        "id" to dashboard.id,
        "organizationId" to dashboard.organization.id,
        "name" to dashboard.name,
        "createdAt" to dashboard.createdAt.toString(),
        "widgetCount" to readWidgets(dashboard).size,
    )

    private fun detail(dashboard: Dashboard) = summary(dashboard) + mapOf(
        "widgets" to readWidgets(dashboard).map { widget ->
            val vehicleId = widgetVehicleId(widget)
            val vehicle = vehicleId?.let { vehicles.findById(it).orElse(null) }
            widget + mapOf(
                "plate" to vehicle?.plate,
                "brand" to vehicle?.brand,
                "model" to vehicle?.let { VehicleCatalog.displayModel(it.brand, it.model) },
                "metricTitle" to (widget["metric"] as? String)?.let { key -> fleet.metricDto(key)["title"] },
                "metricUnit" to (widget["metric"] as? String)?.let { key -> fleet.metricDto(key)["unit"] },
            )
        },
    )
}
