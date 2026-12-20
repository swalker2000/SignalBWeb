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

fun TelemetrySample.hasObdReading(): Boolean = Metric.entries.any { valueOf(it) != null }

fun TelemetrySample.valueOf(metric: Metric): Double? = when (metric) {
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
}
