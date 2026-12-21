package su.lpkm.signalbweb.service

import org.springframework.context.annotation.Lazy
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import su.lpkm.signalbweb.domain.Administrator
import su.lpkm.signalbweb.domain.AlertRule
import su.lpkm.signalbweb.domain.TelemetrySample
import su.lpkm.signalbweb.domain.Vehicle
import su.lpkm.signalbweb.domain.VehicleCatalog
import su.lpkm.signalbweb.domain.extraMap
import su.lpkm.signalbweb.domain.hasObdReading
import su.lpkm.signalbweb.domain.metricKey
import su.lpkm.signalbweb.domain.metricTitle
import su.lpkm.signalbweb.domain.metricUnit
import su.lpkm.signalbweb.domain.valueOf
import su.lpkm.signalbweb.repo.AlertEventRepository
import su.lpkm.signalbweb.repo.AlertRuleRepository
import su.lpkm.signalbweb.repo.TelemetrySampleRepository
import su.lpkm.signalbweb.repo.VehicleRepository
import su.lpkm.signalbweb.web.ApiException
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException

@Service
class FleetService(
    private val directory: DirectoryService,
    private val vehicles: VehicleRepository,
    private val samples: TelemetrySampleRepository,
    private val rules: AlertRuleRepository,
    private val alerts: AlertEventRepository,
    private val upload: DeviceUploadService,
    @Lazy private val dashboards: DashboardService,
) {
    @Transactional(readOnly = true)
    fun vehiclesOf(admin: Administrator, organizationId: Long): List<Map<String, Any?>> {
        directory.requireOrganization(admin, organizationId)
        return vehicles.findByOrganizationId(organizationId).sortedBy { it.plate }.map { vehicleDto(it) }
    }

    @Transactional
    fun createVehicle(
        admin: Administrator,
        organizationId: Long,
        brand: String,
        model: String,
        plate: String,
        autoLogin: String,
        params: List<String>?,
    ): Map<String, Any?> {
        val organization = directory.requireOrganization(admin, organizationId)
        val vehicle = Vehicle(organization = organization)
        applyVehicleFields(vehicle, brand, model, plate, autoLogin, params)
        return vehicleDto(vehicles.save(vehicle))
    }

    @Transactional
    fun updateVehicle(
        admin: Administrator,
        vehicleId: Long,
        brand: String,
        model: String,
        plate: String,
        autoLogin: String,
        params: List<String>?,
    ): Map<String, Any?> {
        val vehicle = requireVehicle(admin, vehicleId)
        applyVehicleFields(vehicle, brand, model, plate, autoLogin, params)
        return vehicleDto(vehicle)
    }

    @Transactional
    fun deleteVehicle(admin: Administrator, vehicleId: Long) {
        deleteVehicleInternal(requireVehicle(admin, vehicleId))
    }

    @Transactional
    fun deleteVehicleInternal(vehicle: Vehicle) {
        dashboards.stripVehicle(vehicle.id)
        alerts.deleteByVehicleId(vehicle.id)
        rules.deleteByVehicleId(vehicle.id)
        samples.deleteByVehicleId(vehicle.id)
        vehicles.delete(vehicle)
    }

    fun applyVehicleFields(
        vehicle: Vehicle,
        brand: String,
        model: String,
        plate: String,
        autoLogin: String,
        params: List<String>? = null,
    ) {
        val nextBrand = required(brand, "марку автомобиля")
        val nextModel = required(model.ifBlank { vehicle.model.orEmpty() }, "модель автомобиля")
        VehicleCatalog.findMake(nextBrand) ?: throw ApiException(400, "Выберите марку из списка")
        val foundModel = VehicleCatalog.findModel(nextBrand, nextModel)
            ?: throw ApiException(400, "Выберите модель из списка для этой марки")
        val storedModel = VehicleCatalog.modelKey(foundModel)
        val nextPlate = normalizePlate(plate)
        val nextLogin = normalizeAutoLogin(autoLogin)
        val samePlate = vehicles.findByOrganizationIdAndPlateIgnoreCase(vehicle.organization.id, nextPlate)
        if (samePlate != null && samePlate.id != vehicle.id) {
            throw ApiException(409, "Автомобиль с таким госномером уже есть в организации")
        }
        val sameLogin = vehicles.findByAutoLoginIgnoreCase(nextLogin)
        if (sameLogin != null && sameLogin.id != vehicle.id) {
            throw ApiException(409, "Такой autoLogin уже занят")
        }
        val modelChanged = vehicle.brand != nextBrand || VehicleCatalog.modelKey(nextBrand, vehicle.model) != storedModel
        vehicle.brand = nextBrand
        vehicle.model = storedModel
        vehicle.plate = nextPlate
        vehicle.autoLogin = nextLogin
        val requested = when {
            params != null -> params
            modelChanged || vehicle.selectedParams.isNullOrBlank() -> null
            else -> VehicleCatalog.parseKeys(vehicle.selectedParams)
        }
        vehicle.selectedParams = VehicleCatalog.joinKeys(VehicleCatalog.resolveKeys(nextBrand, storedModel, requested))
    }

    @Transactional(readOnly = true)
    fun latest(admin: Administrator, vehicleId: Long): Map<String, Any?> {
        val vehicle = requireVehicle(admin, vehicleId)
        val sample = samples.findFirstByVehicleIdOrderByRecordedAtDesc(vehicle.id)
        return mapOf(
            "vehicle" to vehicleDto(vehicle),
            "sample" to sample?.let { sampleDto(it) },
        )
    }

    @Transactional(readOnly = true)
    fun series(
        admin: Administrator,
        vehicleId: Long,
        metricRaw: String,
        fromRaw: String?,
        toRaw: String?,
    ): Map<String, Any?> {
        val vehicle = requireVehicle(admin, vehicleId)
        val metric = metricKey(metricRaw) ?: throw ApiException(400, "Неизвестное показание")
        val to = parseInstant(toRaw) ?: Instant.now()
        val from = parseInstant(fromRaw) ?: to.minusSeconds(6 * 3600)
        if (!from.isBefore(to)) throw ApiException(400, "Начало периода должно быть раньше конца")
        val rows = samples.findByVehicleIdAndRecordedAtBetweenOrderByRecordedAtAsc(vehicle.id, from, to)
        val points = downsample(
            rows.mapNotNull { sample ->
                val value = sample.valueOf(metric) ?: return@mapNotNull null
                mapOf(
                    "t" to sample.recordedAt.toString(),
                    "v" to value,
                    "latitude" to sample.latitude,
                    "longitude" to sample.longitude,
                )
            },
        )
        return mapOf(
            "vehicle" to vehicleDto(vehicle),
            "metric" to metricDto(metric),
            "from" to from.toString(),
            "to" to to.toString(),
            "points" to points,
            "off" to offIntervals(
                vehicle.id,
                from,
                to,
                rows.filter { it.hasObdReading() }.map { it.recordedAt },
            ),
        )
    }

    @Transactional(readOnly = true)
    fun track(
        admin: Administrator,
        vehicleId: Long,
        fromRaw: String?,
        toRaw: String?,
    ): Map<String, Any?> {
        val vehicle = requireVehicle(admin, vehicleId)
        val to = parseInstant(toRaw) ?: Instant.now()
        val from = parseInstant(fromRaw) ?: to.minusSeconds(6 * 3600)
        if (!from.isBefore(to)) throw ApiException(400, "Начало периода должно быть раньше конца")
        val points = downsample(
            samples.findByVehicleIdAndRecordedAtBetweenOrderByRecordedAtAsc(vehicle.id, from, to)
                .mapNotNull { sample ->
                    val latitude = sample.latitude ?: return@mapNotNull null
                    val longitude = sample.longitude ?: return@mapNotNull null
                    mapOf(
                        "t" to sample.recordedAt.toString(),
                        "latitude" to latitude,
                        "longitude" to longitude,
                        "speed" to sample.speed,
                    )
                },
            1200,
        )
        return mapOf(
            "vehicle" to vehicleDto(vehicle),
            "from" to from.toString(),
            "to" to to.toString(),
            "points" to points,
        )
    }

    @Transactional(readOnly = true)
    fun rulesOf(admin: Administrator, vehicleId: Long): List<Map<String, Any?>> {
        requireVehicle(admin, vehicleId)
        return rules.findByVehicleId(vehicleId).sortedBy { it.metric }.map { ruleDto(it) }
    }

    @Transactional
    fun saveRule(admin: Administrator, vehicleId: Long, metricRaw: String, threshold: Double, enabled: Boolean): Map<String, Any?> {
        val vehicle = requireVehicle(admin, vehicleId)
        val metric = metricKey(metricRaw) ?: throw ApiException(400, "Неизвестное показание")
        val rule = rules.findByVehicleIdAndMetric(vehicle.id, metric)
            ?: rules.findByVehicleId(vehicle.id).firstOrNull { metricKey(it.metric) == metric }
            ?: AlertRule(vehicle = vehicle, metric = metric)
        rule.metric = metric
        rule.threshold = threshold
        rule.enabled = enabled
        return ruleDto(rules.save(rule))
    }

    @Transactional
    fun deleteRule(admin: Administrator, ruleId: Long) {
        val rule = rules.findById(ruleId).orElseThrow { ApiException(404, "Правило не найдено") }
        requireVehicle(admin, rule.vehicle.id)
        alerts.detachRule(rule.id)
        rules.delete(rule)
    }

    @Transactional(readOnly = true)
    fun alertsOf(
        admin: Administrator,
        organizationId: Long,
        fromRaw: String?,
        toRaw: String?,
    ): Map<String, Any?> {
        directory.requireOrganization(admin, organizationId)
        val to = parseInstant(toRaw) ?: Instant.now()
        val from = parseInstant(fromRaw) ?: to.minusSeconds(24 * 3600)
        val events = alerts.findByVehicleOrganizationIdAndHappenedAtBetweenOrderByHappenedAtDesc(organizationId, from, to)
        val cars = linkedMapOf<Long, MutableMap<String, Any?>>()
        for (event in events) {
            val bucket = cars.getOrPut(event.vehicle.id) {
                mutableMapOf(
                    "vehicle" to vehicleDto(event.vehicle),
                    "count" to 0,
                    "lastAt" to event.happenedAt.toString(),
                    "metrics" to linkedSetOf<String>(),
                )
            }
            bucket["count"] = (bucket["count"] as Int) + 1
            @Suppress("UNCHECKED_CAST")
            (bucket["metrics"] as MutableSet<String>).add(metricTitle(event.metric))
        }
        return mapOf(
            "from" to from.toString(),
            "to" to to.toString(),
            "vehicles" to cars.values.map { item ->
                item["metrics"] = (item["metrics"] as Set<*>).toList()
                item
            },
            "events" to events.take(300).map { alertDto(it) },
        )
    }

    @Transactional(readOnly = true)
    fun vehicleAlerts(admin: Administrator, vehicleId: Long, fromRaw: String?, toRaw: String?): List<Map<String, Any?>> {
        requireVehicle(admin, vehicleId)
        val to = parseInstant(toRaw) ?: Instant.now()
        val from = parseInstant(fromRaw) ?: to.minusSeconds(24 * 3600)
        return alerts.findByVehicleIdAndHappenedAtBetweenOrderByHappenedAtDesc(
            vehicleId,
            from,
            to,
            PageRequest.of(0, 200),
        ).map { alertDto(it) }
    }

    @Transactional(readOnly = true)
    fun requireVehicleInOrg(organizationId: Long, vehicleId: Long): Vehicle {
        val vehicle = vehicles.findById(vehicleId).orElseThrow { ApiException(404, "Автомобиль не найден") }
        if (vehicle.organization.id != organizationId) throw ApiException(404, "Автомобиль не найден")
        vehicle.organization.name
        return vehicle
    }

    @Transactional(readOnly = true)
    fun requireVehicle(admin: Administrator, vehicleId: Long): Vehicle {
        val vehicle = vehicles.findById(vehicleId).orElseThrow { ApiException(404, "Автомобиль не найден") }
        directory.requireOrganization(admin, vehicle.organization.id)
        vehicle.organization.name
        return vehicle
    }

    @Transactional(readOnly = true)
    fun vehicleForDevice(admin: Administrator, vehicleId: Long): Vehicle = requireVehicle(admin, vehicleId)

    @Transactional(readOnly = true)
    fun vehicleDtoForDevice(admin: Administrator, vehicleId: Long): Map<String, Any?> =
        vehicleDto(requireVehicle(admin, vehicleId)) + upload.snapshot()

    @Transactional(readOnly = true)
    fun vehicleByAutoLogin(admin: Administrator, autoLogin: String): Vehicle {
        val vehicle = vehicles.findByAutoLoginIgnoreCase(normalizeAutoLogin(autoLogin))
            ?: throw ApiException(404, "Автомобиль с таким autoLogin не найден")
        directory.requireOrganization(admin, vehicle.organization.id)
        vehicle.organization.name
        return vehicle
    }

    @Transactional(readOnly = true)
    fun vehicleDtoByAutoLogin(admin: Administrator, autoLogin: String): Map<String, Any?> =
        vehicleDto(vehicleByAutoLogin(admin, autoLogin)) + upload.snapshot()

    @Transactional(readOnly = true)
    fun vehicleDto(vehicle: Vehicle) = mapOf(
        "id" to vehicle.id,
        "organizationId" to vehicle.organization.id,
        "organizationName" to vehicle.organization.name,
        "brand" to vehicle.brand,
        "model" to VehicleCatalog.displayModel(vehicle.brand, vehicle.model),
        "modelKey" to VehicleCatalog.modelKey(vehicle.brand, vehicle.model),
        "plate" to vehicle.plate,
        "autoLogin" to vehicle.autoLogin,
        "lastSeenAt" to vehicle.lastSeenAt?.toString(),
        "obdAvailable" to vehicle.obdAvailable,
        "latitude" to vehicle.lastLatitude,
        "longitude" to vehicle.lastLongitude,
        "params" to selectedKeys(vehicle),
        "metrics" to selectedKeys(vehicle).map { metricDto(it) },
        "parameters" to pollParameters(vehicle),
    )

    fun metricDto(metric: String) = mapOf(
        "key" to metric,
        "title" to metricTitle(metric),
        "unit" to metricUnit(metric),
    )

    fun selectedKeys(vehicle: Vehicle): List<String> {
        val stored = VehicleCatalog.parseKeys(vehicle.selectedParams)
        return stored.ifEmpty { VehicleCatalog.defaultKeys(vehicle.brand, vehicle.model) }
    }

    fun pollParameters(vehicle: Vehicle): List<Map<String, Any?>> {
        val selected = selectedKeys(vehicle).toSet()
        return VehicleCatalog.paramsFor(vehicle.brand, vehicle.model)
            .filter { it.key in selected && it.command.isNotBlank() }
            .map { VehicleCatalog.paramDto(it) }
    }

    private fun sampleDto(sample: TelemetrySample): Map<String, Any?> {
        val values = linkedMapOf<String, Any?>(
            "recordedAt" to sample.recordedAt.toString(),
            "speed" to sample.speed,
            "rpm" to sample.rpm,
            "coolantTemp" to sample.coolantTemp,
            "intakeTemp" to sample.intakeTemp,
            "ambientTemp" to sample.ambientTemp,
            "oilTemp" to sample.oilTemp,
            "throttle" to sample.throttle,
            "pedal" to sample.pedal,
            "fuelLevel" to sample.fuelLevel,
            "engineLoad" to sample.engineLoad,
            "absLoad" to sample.absLoad,
            "map" to sample.map,
            "barometric" to sample.barometric,
            "maf" to sample.maf,
            "fuelRate" to sample.fuelRate,
            "timingAdvance" to sample.timingAdvance,
            "runtime" to sample.runtime,
            "voltage" to sample.voltage,
            "latitude" to sample.latitude,
            "longitude" to sample.longitude,
            "obdAvailable" to sample.obdAvailable,
        )
        sample.extraMap().forEach { (key, value) -> values.putIfAbsent(key, value) }
        return values
    }

    private fun ruleDto(rule: AlertRule) = mapOf(
        "id" to rule.id,
        "vehicleId" to rule.vehicle.id,
        "metric" to (metricKey(rule.metric) ?: rule.metric),
        "title" to metricTitle(rule.metric),
        "unit" to metricUnit(rule.metric),
        "threshold" to rule.threshold,
        "enabled" to rule.enabled,
    )

    private fun alertDto(event: su.lpkm.signalbweb.domain.AlertEvent) = mapOf(
        "id" to event.id,
        "vehicleId" to event.vehicle.id,
        "brand" to event.vehicle.brand,
        "plate" to event.vehicle.plate,
        "metric" to (metricKey(event.metric) ?: event.metric),
        "title" to metricTitle(event.metric),
        "unit" to metricUnit(event.metric),
        "value" to event.measuredValue,
        "threshold" to event.threshold,
        "happenedAt" to event.happenedAt.toString(),
    )

    private fun offIntervals(
        vehicleId: Long,
        from: Instant,
        to: Instant,
        inRange: List<Instant>,
    ): List<Map<String, String>> {
        val gap = Duration.ofMinutes(3)
        val nearest = PageRequest.of(0, 1)
        val before = samples.findObdReadingsBefore(vehicleId, from, nearest).firstOrNull()?.recordedAt
        val after = samples.findObdReadingsAfter(vehicleId, to, nearest).firstOrNull()?.recordedAt
        val marks = buildList {
            if (before != null) add(before)
            addAll(inRange)
            if (after != null) add(after)
        }
        fun clip(start: Instant, end: Instant): Map<String, String>? {
            val left = if (start.isBefore(from)) from else start
            val right = if (end.isAfter(to)) to else end
            if (!left.isBefore(right)) return null
            return mapOf("from" to left.toString(), "to" to right.toString())
        }
        val result = mutableListOf<Map<String, String>>()
        if (marks.isEmpty()) {
            if (Duration.between(from, to) >= gap) {
                result += mapOf("from" to from.toString(), "to" to to.toString())
            }
            return result
        }
        if (before == null && Duration.between(from, marks.first()) >= gap) {
            clip(from, marks.first())?.let { result += it }
        }
        for (index in 0 until marks.lastIndex) {
            val start = marks[index]
            val end = marks[index + 1]
            if (Duration.between(start, end) > gap) {
                clip(start.plus(gap), end)?.let { result += it }
            }
        }
        if (after == null && Duration.between(marks.last(), to) > gap) {
            clip(marks.last().plus(gap), to)?.let { result += it }
        }
        return result
    }

    private fun downsample(points: List<Map<String, Any?>>, limit: Int = 480): List<Map<String, Any?>> {
        if (points.size <= limit) return points
        val step = points.size.toDouble() / limit
        return (0 until limit).map { index -> points[(index * step).toInt().coerceAtMost(points.lastIndex)] }
    }

    private fun required(value: String, label: String): String {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) throw ApiException(400, "Укажите $label")
        return trimmed
    }

    private fun normalizePlate(raw: String): String {
        val value = raw.trim().uppercase().replace(" ", "")
        if (value.length < 4 || value.length > 16) throw ApiException(400, "Укажите госномер автомобиля")
        return value
    }

    private fun normalizeAutoLogin(raw: String): String {
        val value = raw.trim()
        if (!value.matches(Regex("^[\\p{L}\\p{N}._-]{3,64}$"))) {
            throw ApiException(400, "autoLogin: от 3 до 64 символов, буквы, цифры, точка, _ или -")
        }
        return value
    }

    companion object {
        fun parseInstant(raw: String?): Instant? {
            val value = raw?.trim().orEmpty()
            if (value.isEmpty()) return null
            return try {
                Instant.parse(value)
            } catch (_: DateTimeParseException) {
                try {
                    Instant.parse(value + "Z")
                } catch (_: DateTimeParseException) {
                    throw ApiException(400, "Дата должна быть в формате ISO-8601")
                }
            }
        }
    }
}
