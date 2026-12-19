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
    THROTTLE("throttle", "Дроссель", "%"),
    FUEL_LEVEL("fuelLevel", "Топливо", "%"),
    ENGINE_LOAD("engineLoad", "Нагрузка", "%"),
    VOLTAGE("voltage", "Напряжение", "В");

    companion object {
        fun byKey(raw: String): Metric? = entries.firstOrNull { it.key == raw || it.name == raw }
    }
}

fun TelemetrySample.valueOf(metric: Metric): Double? = when (metric) {
    Metric.SPEED -> speed
    Metric.RPM -> rpm
    Metric.COOLANT_TEMP -> coolantTemp
    Metric.INTAKE_TEMP -> intakeTemp
    Metric.THROTTLE -> throttle
    Metric.FUEL_LEVEL -> fuelLevel
    Metric.ENGINE_LOAD -> engineLoad
    Metric.VOLTAGE -> voltage
}
