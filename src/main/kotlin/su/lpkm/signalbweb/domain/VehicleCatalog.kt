package su.lpkm.signalbweb.domain

enum class Powertrain { PETROL, DIESEL, HYBRID, ELECTRIC }

enum class ParamGroup(val title: String) {
    ENGINE("Двигатель"),
    FUEL("Топливо"),
    TEMPERATURE("Температуры"),
    PRESSURE("Давления и расход"),
    ELECTRIC("Электрика"),
    COMFORT("Комфорт и кузов"),
}

data class ParamDef(
    val key: String,
    val title: String,
    val unit: String,
    val group: ParamGroup,
    val command: String,
    val formula: String,
    val header: String = "",
    val minBytes: Int = 1,
    val powertrains: Set<Powertrain> = Powertrain.entries.toSet(),
    val defaultEnabled: Boolean = true,
    val column: Boolean = false,
)

data class VehicleModel(
    val name: String,
    val powertrain: Powertrain,
    val extras: List<ParamDef> = emptyList(),
)

data class VehicleMake(
    val name: String,
    val models: List<VehicleModel>,
)

object VehicleCatalog {
    private val petrol = setOf(Powertrain.PETROL, Powertrain.HYBRID)
    private val combustion = setOf(Powertrain.PETROL, Powertrain.DIESEL, Powertrain.HYBRID)
    private val diesel = setOf(Powertrain.DIESEL)
    private val hybrid = setOf(Powertrain.HYBRID, Powertrain.ELECTRIC)
    private val iceAndEv = Powertrain.entries.toSet()

    val standard: List<ParamDef> = listOf(
        p("speed", "Скорость", "км/ч", ParamGroup.ENGINE, "010D", "A", column = true),
        p("rpm", "Обороты", "об/мин", ParamGroup.ENGINE, "010C", "(A*256+B)/4", minBytes = 2, trains = combustion, column = true),
        p("engineLoad", "Нагрузка", "%", ParamGroup.ENGINE, "0104", "A*100/255", trains = combustion, column = true),
        p("absLoad", "Абсолютная нагрузка", "%", ParamGroup.ENGINE, "0143", "((A*256)+B)*100/255", minBytes = 2, trains = combustion, column = true),
        p("throttle", "Дроссель", "%", ParamGroup.ENGINE, "0111", "A*100/255", trains = combustion, column = true),
        p("relThrottle", "Относительный дроссель", "%", ParamGroup.ENGINE, "0145", "A*100/255", trains = combustion),
        p("throttleB", "Дроссель B", "%", ParamGroup.ENGINE, "0147", "A*100/255", trains = combustion),
        p("throttleC", "Дроссель C", "%", ParamGroup.ENGINE, "0148", "A*100/255", trains = combustion),
        p("pedal", "Педаль газа", "%", ParamGroup.ENGINE, "0149", "A*100/255", column = true),
        p("pedalE", "Педаль газа E", "%", ParamGroup.ENGINE, "014A", "A*100/255"),
        p("pedalF", "Педаль газа F", "%", ParamGroup.ENGINE, "014B", "A*100/255"),
        p("commandedThrottle", "Заданный дроссель", "%", ParamGroup.ENGINE, "014C", "A*100/255", trains = combustion),
        p("timingAdvance", "Угол опережения", "°", ParamGroup.ENGINE, "010E", "A/2-64", trains = petrol, column = true),
        p("runtime", "Время работы двигателя", "с", ParamGroup.ENGINE, "011F", "A*256+B", minBytes = 2, trains = combustion, column = true),
        p("driverTorque", "Запрошенный момент", "%", ParamGroup.ENGINE, "0161", "A-125", trains = combustion),
        p("actualTorque", "Фактический момент", "%", ParamGroup.ENGINE, "0162", "A-125", trains = combustion),
        p("referenceTorque", "Опорный момент", "Н·м", ParamGroup.ENGINE, "0163", "A*256+B", minBytes = 2, trains = combustion),
        p("coolantTemp", "Температура ОЖ", "°C", ParamGroup.TEMPERATURE, "0105", "A-40", trains = combustion, column = true),
        p("intakeTemp", "Температура впуска", "°C", ParamGroup.TEMPERATURE, "010F", "A-40", trains = combustion, column = true),
        p("ambientTemp", "Температура воздуха вокруг турбины", "°C", ParamGroup.TEMPERATURE, "0146", "A-40", column = true),
        p("oilTemp", "Температура масла", "°C", ParamGroup.TEMPERATURE, "015C", "A-40", trains = combustion, column = true),
        p("catalystTemp", "Температура катализатора", "°C", ParamGroup.TEMPERATURE, "013C", "(A*256+B)/10-40", minBytes = 2, trains = combustion),
        p("map", "Давление во впуске", "кПа", ParamGroup.PRESSURE, "010B", "A", trains = combustion, column = true),
        p("barometric", "Атмосферное давление", "кПа", ParamGroup.PRESSURE, "0133", "A", column = true),
        p("maf", "Расход воздуха", "г/с", ParamGroup.PRESSURE, "0110", "(A*256+B)/100", minBytes = 2, trains = combustion, column = true),
        p("maxMaf", "Максимальный расход воздуха", "г/с", ParamGroup.PRESSURE, "0150", "A*10", trains = combustion),
        p("fuelRate", "Расход топлива", "л/ч", ParamGroup.FUEL, "015E", "(A*256+B)/20", minBytes = 2, trains = combustion, column = true),
        p("fuelLevel", "Топливо", "%", ParamGroup.FUEL, "012F", "A*100/255", trains = combustion, column = true),
        p("fuelPressure", "Давление топлива", "кПа", ParamGroup.FUEL, "010A", "A*3", trains = combustion),
        p("fuelRailVac", "Давление в рампе относительно впуска", "кПа", ParamGroup.FUEL, "0122", "((A*256)+B)*0.079", minBytes = 2, trains = combustion),
        p("fuelRail", "Давление в рампе", "кПа", ParamGroup.FUEL, "0123", "((A*256)+B)*10", minBytes = 2, trains = diesel + petrol),
        p("stftB1", "Краткосрочная коррекция B1", "%", ParamGroup.FUEL, "0106", "A/1.28-100", trains = petrol),
        p("ltftB1", "Долгосрочная коррекция B1", "%", ParamGroup.FUEL, "0107", "A/1.28-100", trains = petrol),
        p("stftB2", "Краткосрочная коррекция B2", "%", ParamGroup.FUEL, "0108", "A/1.28-100", trains = petrol),
        p("ltftB2", "Долгосрочная коррекция B2", "%", ParamGroup.FUEL, "0109", "A/1.28-100", trains = petrol),
        p("ethanol", "Этанол", "%", ParamGroup.FUEL, "0152", "A*100/255", trains = petrol),
        p("commandedEgr", "Заданный EGR", "%", ParamGroup.ENGINE, "012C", "A*100/255", trains = diesel),
        p("egrError", "Ошибка EGR", "%", ParamGroup.ENGINE, "012D", "A/1.28-100", trains = diesel),
        p("evapPurge", "Продувка адсорбера", "%", ParamGroup.FUEL, "012E", "A*100/255", trains = petrol),
        p("voltage", "Напряжение", "В", ParamGroup.ELECTRIC, "0142", "(A*256+B)/1000", minBytes = 2, column = true),
        p("hybridBattery", "Заряд тяговой батареи", "%", ParamGroup.ELECTRIC, "015B", "A*100/255", trains = hybrid),
        p("distanceMil", "Пробег с горящей ошибкой", "км", ParamGroup.ENGINE, "0121", "A*256+B", minBytes = 2),
        p("distanceClear", "Пробег после сброса ошибок", "км", ParamGroup.ENGINE, "0131", "A*256+B", minBytes = 2),
        p("warmups", "Прогревы после сброса ошибок", "", ParamGroup.ENGINE, "0130", "A", trains = combustion),
        p("headlights", "Фары", "", ParamGroup.COMFORT, "", "A", defaultEnabled = false),
        p("wipers", "Дворники", "", ParamGroup.COMFORT, "", "A", defaultEnabled = false),
        p("climate", "Климат-контроль", "", ParamGroup.COMFORT, "", "A", defaultEnabled = false),
        p("cabinComfort", "Комфорт в салоне", "", ParamGroup.COMFORT, "", "A", defaultEnabled = false),
    )

    val makes: List<VehicleMake> = listOf(
        make("УАЗ", petrol("Патриот"), petrol("Хантер"), petrol("Пикап"), petrol("Профи"), petrol("Буханка"), diesel("Патриот Дизель")),
        make("Lada", petrol("Granta"), petrol("Vesta"), petrol("Largus"), petrol("Niva Legend"), petrol("Niva Travel"), petrol("Iskra"), petrol("Aura")),
        make("GAZ", petrol("Газель Next"), diesel("Газель Next Дизель"), petrol("Газель NN"), diesel("Газель NN Дизель"), petrol("Соболь NN"), diesel("Валдай Next")),
        make("КАМАЗ", diesel("5490"), diesel("65115"), diesel("43118"), diesel("Компас")),
        make("Москвич", petrol("3"), electric("3е"), petrol("6"), petrol("8")),
        make("Evolute", electric("i-PRO"), electric("i-JOY"), hybrid("i-SPACE")),
        make("Toyota", petrol("Camry"), hybrid("Camry Hybrid"), petrol("RAV4"), hybrid("RAV4 Hybrid"), petrol("Land Cruiser Prado"), diesel("Land Cruiser Prado"), petrol("Corolla"), hybrid("Corolla Hybrid"), diesel("Hilux")),
        make("Lexus", petrol("RX"), hybrid("RX Hybrid"), petrol("NX"), hybrid("NX Hybrid"), petrol("LX"), petrol("ES")),
        make("Hyundai", petrol("Solaris"), petrol("Creta"), petrol("Tucson"), diesel("Tucson"), petrol("Santa Fe"), diesel("Santa Fe"), hybrid("Sonata Hybrid")),
        make("Kia", petrol("Rio"), petrol("Sportage"), diesel("Sportage"), petrol("Sorento"), diesel("Sorento"), petrol("K5"), hybrid("K5 Hybrid")),
        make("Volkswagen", petrol("Polo"), petrol("Tiguan"), diesel("Tiguan"), petrol("Passat"), diesel("Passat"), petrol("Touareg"), diesel("Touareg")),
        make("Skoda", petrol("Rapid"), petrol("Octavia"), diesel("Octavia"), petrol("Kodiaq"), diesel("Kodiaq"), petrol("Karoq")),
        make("BMW", petrol("3 Series"), diesel("3 Series"), petrol("5 Series"), diesel("5 Series"), petrol("X3"), diesel("X3"), petrol("X5"), diesel("X5"), hybrid("X5 xDrive45e")),
        make("Mercedes-Benz", petrol("C-Class"), diesel("C-Class"), petrol("E-Class"), diesel("E-Class"), petrol("GLC"), diesel("GLC"), petrol("Sprinter"), diesel("Sprinter")),
        make("Audi", petrol("A4"), diesel("A4"), petrol("A6"), diesel("A6"), petrol("Q5"), diesel("Q5"), petrol("Q7"), diesel("Q7")),
        make("Ford", petrol("Focus"), petrol("Kuga"), diesel("Kuga"), diesel("Transit"), petrol("Explorer")),
        make("Nissan", petrol("Qashqai"), petrol("X-Trail"), hybrid("X-Trail e-Power"), petrol("Terrano"), diesel("Navara")),
        make("Renault", petrol("Logan"), petrol("Duster"), diesel("Duster"), petrol("Kaptur"), petrol("Arkana")),
        make("Chevrolet", petrol("Niva"), petrol("Cruze"), petrol("Tahoe"), diesel("Tahoe")),
        make("Geely", petrol("Coolray"), petrol("Atlas"), petrol("Monjaro"), petrol("Okavango"), hybrid("Atlas Hybrid")),
        make("Chery", petrol("Tiggo 4"), petrol("Tiggo 7 Pro"), petrol("Tiggo 8 Pro"), hybrid("Tiggo 8 Pro Hybrid")),
        make("Haval", petrol("Jolion"), petrol("F7"), petrol("Dargo"), petrol("H9"), hybrid("H6 Hybrid")),
        make("Changan", petrol("CS35 Plus"), petrol("CS55 Plus"), petrol("CS75 Plus"), petrol("UNI-K"), petrol("Hunter Plus")),
        make("Mitsubishi", petrol("Outlander"), hybrid("Outlander PHEV"), petrol("Pajero Sport"), diesel("Pajero Sport"), petrol("L200"), diesel("L200")),
        make("Mazda", petrol("CX-5"), diesel("CX-5"), petrol("CX-9"), petrol("6"), petrol("CX-30")),
        make("Honda", petrol("CR-V"), hybrid("CR-V Hybrid"), petrol("Pilot"), petrol("Civic")),
        make("Subaru", petrol("Forester"), petrol("Outback"), petrol("XV"), petrol("Legacy")),
        make("Volvo", petrol("XC60"), diesel("XC60"), hybrid("XC60 Recharge"), petrol("XC90"), diesel("XC90"), hybrid("XC90 Recharge")),
        make("Great Wall", diesel("Poer"), petrol("Wingle 7")),
    )

    private val makeByName = makes.associateBy { it.name.lowercase() }
    private val paramByKey = (standard + makes.flatMap { make -> make.models.flatMap { it.extras } }).associateBy { it.key }

    fun makesDto(): List<Map<String, Any?>> = makes.map { make ->
        mapOf(
            "name" to make.name,
            "models" to make.models.map { model ->
                mapOf(
                    "name" to model.name,
                    "key" to modelKey(model),
                    "label" to modelLabel(make, model),
                    "powertrain" to model.powertrain.name.lowercase(),
                )
            },
        )
    }

    fun findMake(brand: String): VehicleMake? = makeByName[brand.trim().lowercase()]

    fun findModel(brand: String, model: String?): VehicleModel? {
        val make = findMake(brand) ?: return null
        val raw = model.orEmpty().trim()
        if (raw.isBlank()) return null
        make.models.firstOrNull { modelKey(it).equals(raw, ignoreCase = true) }?.let { return it }
        make.models.firstOrNull { modelLabel(make, it).equals(raw, ignoreCase = true) }?.let { return it }
        val byName = make.models.filter { it.name.equals(raw, ignoreCase = true) }
        return byName.singleOrNull() ?: byName.firstOrNull()
    }

    fun modelKey(model: VehicleModel): String = "${model.name}|${model.powertrain.name.lowercase()}"

    fun modelKey(brand: String, model: String?): String =
        findModel(brand, model)?.let { modelKey(it) } ?: model.orEmpty()

    fun displayModel(brand: String, model: String?): String {
        val make = findMake(brand) ?: return model.orEmpty()
        val found = findModel(brand, model) ?: return model.orEmpty()
        return modelLabel(make, found)
    }

    fun canonicalModel(brand: String, model: String): String =
        findModel(brand, model)?.let { modelKey(it) } ?: model

    private fun modelLabel(make: VehicleMake, model: VehicleModel): String {
        val duplicates = make.models.count { it.name.equals(model.name, ignoreCase = true) } > 1
        return if (duplicates) "${model.name} · ${powertrainTitle(model.powertrain)}" else model.name
    }

    private fun powertrainTitle(powertrain: Powertrain): String = when (powertrain) {
        Powertrain.PETROL -> "бензин"
        Powertrain.DIESEL -> "дизель"
        Powertrain.HYBRID -> "гибрид"
        Powertrain.ELECTRIC -> "электро"
    }

    fun requireModel(brand: String, model: String): VehicleModel =
        findModel(brand, model) ?: throw IllegalArgumentException("unknown model")

    fun paramsFor(brand: String, model: String?): List<ParamDef> {
        val found = findModel(brand, model)
        val train = found?.powertrain ?: Powertrain.PETROL
        val extras = found?.extras.orEmpty()
        return (standard.filter { train in it.powertrains } + extras).distinctBy { it.key }
    }

    fun paramsDto(brand: String, model: String): List<Map<String, Any?>> =
        paramsFor(brand, model).map { paramDto(it) }

    fun paramDto(param: ParamDef) = mapOf(
        "key" to param.key,
        "title" to param.title,
        "unit" to param.unit,
        "group" to param.group.name.lowercase(),
        "groupTitle" to param.group.title,
        "command" to param.command,
        "header" to param.header,
        "formula" to param.formula,
        "minBytes" to param.minBytes,
        "defaultEnabled" to param.defaultEnabled,
    )

    fun byKey(key: String): ParamDef? = paramByKey[key] ?: standard.firstOrNull { it.key == key }

    fun defaultKeys(brand: String, model: String?): List<String> =
        paramsFor(brand, model).filter { it.defaultEnabled }.map { it.key }

    fun parseKeys(raw: String?): List<String> =
        raw.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    fun joinKeys(keys: Collection<String>): String = keys.distinct().joinToString(",")

    fun resolveKeys(brand: String, model: String?, requested: Collection<String>?): List<String> {
        val available = paramsFor(brand, model).map { it.key }.toSet()
        val keys = requested?.map { it.trim() }?.filter { it in available }.orEmpty()
        return keys.ifEmpty { defaultKeys(brand, model) }
    }

    fun metricDto(param: ParamDef) = mapOf(
        "key" to param.key,
        "title" to param.title,
        "unit" to param.unit,
    )

    private fun p(
        key: String,
        title: String,
        unit: String,
        group: ParamGroup,
        command: String,
        formula: String,
        minBytes: Int = 1,
        trains: Set<Powertrain> = iceAndEv,
        defaultEnabled: Boolean = true,
        column: Boolean = false,
        header: String = "",
    ) = ParamDef(key, title, unit, group, command, formula, header, minBytes, trains, defaultEnabled, column)

    private fun make(name: String, vararg models: VehicleModel) = VehicleMake(name, models.toList())
    private fun petrol(name: String) = VehicleModel(name, Powertrain.PETROL)
    private fun diesel(name: String) = VehicleModel(name, Powertrain.DIESEL)
    private fun hybrid(name: String) = VehicleModel(name, Powertrain.HYBRID)
    private fun electric(name: String) = VehicleModel(name, Powertrain.ELECTRIC)
}
