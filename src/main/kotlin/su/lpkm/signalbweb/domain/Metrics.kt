package su.lpkm.signalbweb.domain

enum class Metric(
    val key: String,
    val title: String,
    val unit: String,
) {
    SPEED("speed", "Скорость", "км/ч"),
    RPM("rpm", "Обороты", "об/мин"),
    COOLANT_TEMP("coolantTemp", "Температура ОЖ", "°C"),
    INTAKE_TEMP("intakeTemp", "Температура впуска", "°C"),
    AMBIENT_TEMP("ambientTemp", "Температура воздуха вокруг турбины", "°C"),
    OIL_TEMP("oilTemp", "Температура масла", "°C"),
    THROTTLE("throttle", "Дроссель", "%"),
    PEDAL("pedal", "Педаль газа", "%"),
    FUEL_LEVEL("fuelLevel", "Топливо", "%"),
    ENGINE_LOAD("engineLoad", "Нагрузка", "%"),
    ABS_LOAD("absLoad", "Абсолютная нагрузка", "%"),
    MAP("map", "Давление во впуске", "кПа"),
    BAROMETRIC("barometric", "Атмосферное давление", "кПа"),
    MAF("maf", "Расход воздуха", "г/с"),
    FUEL_RATE("fuelRate", "Расход топлива", "л/ч"),
    TIMING("timingAdvance", "Угол опережения", "°"),
    RUNTIME("runtime", "Время работы двигателя", "с"),
    VOLTAGE("voltage", "Напряжение", "В");

    companion object {
        fun byKey(raw: String): Metric? = entries.firstOrNull { it.key == raw || it.name == raw }
    }
}

fun TelemetrySample.hasObdReading(): Boolean =
    Metric.entries.any { valueOf(it) != null } || extraMap().isNotEmpty()

fun TelemetrySample.valueOf(metric: Metric): Double? = valueOf(metric.key)

fun TelemetrySample.valueOf(key: String): Double? {
    val column = when (Metric.byKey(key)) {
        Metric.SPEED -> speed
        Metric.RPM -> rpm
        Metric.COOLANT_TEMP -> coolantTemp
        Metric.INTAKE_TEMP -> intakeTemp
        Metric.AMBIENT_TEMP -> ambientTemp
        Metric.OIL_TEMP -> oilTemp
        Metric.THROTTLE -> throttle
        Metric.PEDAL -> pedal
        Metric.FUEL_LEVEL -> fuelLevel
        Metric.ENGINE_LOAD -> engineLoad
        Metric.ABS_LOAD -> absLoad
        Metric.MAP -> map
        Metric.BAROMETRIC -> barometric
        Metric.MAF -> maf
        Metric.FUEL_RATE -> fuelRate
        Metric.TIMING -> timingAdvance
        Metric.RUNTIME -> runtime
        Metric.VOLTAGE -> voltage
        null -> null
    }
    return column ?: extraMap()[key]
}

fun TelemetrySample.extraMap(): Map<String, Double> = parseExtra(extraJson)

fun parseExtra(raw: String?): Map<String, Double> {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty() || text == "{}") return emptyMap()
    val body = text.removePrefix("{").removeSuffix("}")
    if (body.isBlank()) return emptyMap()
    val result = linkedMapOf<String, Double>()
    for (part in body.split(',')) {
        val idx = part.indexOf(':')
        if (idx <= 0) continue
        val key = part.substring(0, idx).trim().trim('"')
        val value = part.substring(idx + 1).trim().toDoubleOrNull() ?: continue
        if (key.isNotEmpty()) result[key] = value
    }
    return result
}

fun writeExtra(values: Map<String, Double>): String? {
    if (values.isEmpty()) return null
    return values.entries.joinToString(prefix = "{", postfix = "}") { (key, value) ->
        "\"$key\":$value"
    }
}

fun metricTitle(key: String): String =
    VehicleCatalog.byKey(key)?.title ?: Metric.byKey(key)?.title ?: key

fun metricUnit(key: String): String =
    VehicleCatalog.byKey(key)?.unit ?: Metric.byKey(key)?.unit ?: ""

fun metricKey(raw: String): String? {
    val value = raw.trim()
    if (value.isEmpty()) return null
    VehicleCatalog.byKey(value)?.let { return it.key }
    Metric.byKey(value)?.let { return it.key }
    return VehicleCatalog.standard.firstOrNull { it.key.equals(value, true) }?.key
}
