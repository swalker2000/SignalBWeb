package su.lpkm.signalbweb.service

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import su.lpkm.signalbweb.domain.Administrator
import su.lpkm.signalbweb.domain.AlertEvent
import su.lpkm.signalbweb.domain.AlertRule
import su.lpkm.signalbweb.domain.Metric
import su.lpkm.signalbweb.domain.TelemetrySample
import su.lpkm.signalbweb.domain.Vehicle
import su.lpkm.signalbweb.domain.VehicleCatalog
import su.lpkm.signalbweb.domain.valueOf
import su.lpkm.signalbweb.domain.writeExtra
import su.lpkm.signalbweb.repo.AlertEventRepository
import su.lpkm.signalbweb.repo.AlertRuleRepository
import su.lpkm.signalbweb.repo.TelemetrySampleRepository
import su.lpkm.signalbweb.repo.VehicleRepository
import su.lpkm.signalbweb.web.ApiException
import java.time.Instant

@Service
class TelemetryService(
    private val fleet: FleetService,
    private val vehicles: VehicleRepository,
    private val samples: TelemetrySampleRepository,
    private val rules: AlertRuleRepository,
    private val alerts: AlertEventRepository,
) {
    @Transactional
    fun ingest(admin: Administrator, body: Map<String, Any?>): Map<String, Any?> {
        val vehicleId = longValue(body["vehicleId"]) ?: throw ApiException(400, "Укажите vehicleId")
        val vehicle = fleet.vehicleForDevice(admin, vehicleId)
        val obdAvailable = boolValue(body["obdAvailable"]) ?: vehicle.obdAvailable
        vehicle.obdAvailable = obdAvailable
        vehicle.lastSeenAt = Instant.now()
        applyPosition(vehicle, doubleValue(body["latitude"]), doubleValue(body["longitude"]))
        val rawSamples = body["samples"] as? List<*> ?: emptyList<Any>()
        val parsed = rawSamples.mapNotNull { item -> parseSample(vehicle, item, obdAvailable) }
        if (parsed.isNotEmpty()) {
            var previous = samples.findFirstByVehicleIdOrderByRecordedAtDesc(vehicle.id)
            val enabledRules = rules.findByVehicleIdAndEnabledTrue(vehicle.id)
            samples.saveAll(parsed)
            val events = mutableListOf<AlertEvent>()
            for (sample in parsed) {
                applyPosition(vehicle, sample.latitude, sample.longitude)
                events += evaluate(vehicle, sample, previous, enabledRules)
                previous = sample
            }
            if (events.isNotEmpty()) alerts.saveAll(events)
        } else if (rawSamples.isEmpty()) {
            evaluateStatus(vehicle, obdAvailable)
        }
        vehicles.save(vehicle)
        return mapOf("ok" to true, "stored" to parsed.size, "vehicleId" to vehicle.id)
    }

    @Transactional
    fun status(admin: Administrator, body: Map<String, Any?>): Map<String, Any?> {
        val vehicleId = longValue(body["vehicleId"]) ?: throw ApiException(400, "Укажите vehicleId")
        val vehicle = fleet.vehicleForDevice(admin, vehicleId)
        val obdAvailable = boolValue(body["obdAvailable"]) ?: false
        vehicle.obdAvailable = obdAvailable
        vehicle.lastSeenAt = Instant.now()
        applyPosition(vehicle, doubleValue(body["latitude"]), doubleValue(body["longitude"]))
        vehicles.save(vehicle)
        return mapOf(
            "ok" to true,
            "obdAvailable" to vehicle.obdAvailable,
            "latitude" to vehicle.lastLatitude,
            "longitude" to vehicle.lastLongitude,
        )
    }

    private fun parseSample(vehicle: Vehicle, item: Any?, obdAvailable: Boolean): TelemetrySample? {
        val row = item as? Map<*, *> ?: return null
        val extras = linkedMapOf<String, Double>()
        for ((rawKey, rawValue) in row) {
            val key = rawKey?.toString() ?: continue
            if (key in SAMPLE_META || Metric.byKey(key) != null) continue
            if (VehicleCatalog.byKey(key) == null) continue
            doubleValue(rawValue)?.let { extras[key] = it }
        }
        return TelemetrySample(
            vehicle = vehicle,
            recordedAt = instantValue(row["recordedAt"]) ?: Instant.now(),
            speed = doubleValue(row["speed"]),
            rpm = doubleValue(row["rpm"]),
            coolantTemp = doubleValue(row["coolantTemp"]),
            intakeTemp = doubleValue(row["intakeTemp"]),
            ambientTemp = doubleValue(row["ambientTemp"]),
            oilTemp = doubleValue(row["oilTemp"]),
            throttle = doubleValue(row["throttle"]),
            pedal = doubleValue(row["pedal"]),
            fuelLevel = doubleValue(row["fuelLevel"]),
            engineLoad = doubleValue(row["engineLoad"]),
            absLoad = doubleValue(row["absLoad"]),
            map = doubleValue(row["map"]),
            barometric = doubleValue(row["barometric"]),
            maf = doubleValue(row["maf"]),
            fuelRate = doubleValue(row["fuelRate"]),
            timingAdvance = doubleValue(row["timingAdvance"]),
            runtime = doubleValue(row["runtime"]),
            voltage = doubleValue(row["voltage"]),
            extraJson = writeExtra(extras),
            latitude = doubleValue(row["latitude"]),
            longitude = doubleValue(row["longitude"]),
            obdAvailable = boolValue(row["obdAvailable"]) ?: obdAvailable,
        )
    }

    private fun applyPosition(vehicle: Vehicle, latitude: Double?, longitude: Double?) {
        if (latitude == null || longitude == null) return
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return
        vehicle.lastLatitude = latitude
        vehicle.lastLongitude = longitude
    }

    private fun evaluate(
        vehicle: Vehicle,
        sample: TelemetrySample,
        previous: TelemetrySample?,
        enabledRules: List<AlertRule>,
    ): List<AlertEvent> {
        val events = mutableListOf<AlertEvent>()
        for (rule in enabledRules) {
            val value = sample.valueOf(rule.metric) ?: continue
            if (value <= rule.threshold) continue
            val previousValue = previous?.valueOf(rule.metric)
            if (previousValue != null && previousValue > rule.threshold) continue
            events += AlertEvent(
                vehicle = vehicle,
                rule = rule,
                metric = rule.metric,
                measuredValue = value,
                threshold = rule.threshold,
                happenedAt = sample.recordedAt,
            )
        }
        return events
    }

    private fun evaluateStatus(vehicle: Vehicle, obdAvailable: Boolean) {
        vehicle.obdAvailable = obdAvailable
    }

    companion object {
        private val SAMPLE_META = setOf(
            "recordedAt", "latitude", "longitude", "obdAvailable",
        )
    }

    private fun longValue(value: Any?): Long? = when (value) {
        is Number -> value.toLong()
        is String -> value.trim().toLongOrNull()
        else -> null
    }

    private fun doubleValue(value: Any?): Double? = when (value) {
        null -> null
        is Number -> value.toDouble()
        is String -> value.trim().replace(',', '.').toDoubleOrNull()
        else -> null
    }

    private fun boolValue(value: Any?): Boolean? = when (value) {
        is Boolean -> value
        is String -> when (value.trim().lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            else -> null
        }
        else -> null
    }

    private fun instantValue(value: Any?): Instant? {
        val raw = value?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return FleetService.parseInstant(raw)
    }
}
