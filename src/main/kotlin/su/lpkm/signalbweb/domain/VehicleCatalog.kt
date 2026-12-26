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
        p("ambientTemp", "Температура окружающего воздуха", "°C", ParamGroup.TEMPERATURE, "0146", "A-40", column = true),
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
        make(
            "BMW",
            petrol("3 Series"), diesel("3 Series"), petrol("5 Series"), diesel("5 Series"),
            petrol("X3"), diesel("X3"), petrol("X5"), diesel("X5"), hybrid("X5 xDrive45e"),
            petrol("R 1250 GS"), petrol("R 1300 GS"), petrol("F 900 GS"), petrol("S 1000 RR"), petrol("G 310 GS"), petrol("R 1250 RT"),
        ),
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
        make(
            "Mitsubishi",
            petrol("Outlander"), hybrid("Outlander PHEV"), petrol("Pajero Sport"), diesel("Pajero Sport"),
            petrol("L200"), diesel("L200"),
            petrol("Pajero 4", pajeroPetrol()), diesel("Pajero 4", pajeroDiesel()),
        ),
        make("Mazda", petrol("CX-5"), diesel("CX-5"), petrol("CX-9"), petrol("6"), petrol("CX-30")),
        make(
            "Honda",
            petrol("CR-V"), hybrid("CR-V Hybrid"), petrol("Pilot"), petrol("Civic"),
            petrol("CB500F"), petrol("CB500X"), petrol("CB650R"), petrol("CBR650R"),
            petrol("Africa Twin"), petrol("NC750X"), petrol("Gold Wing"),
        ),
        make("Subaru", petrol("Forester"), petrol("Outback"), petrol("XV"), petrol("Legacy")),
        make("Volvo", petrol("XC60"), diesel("XC60"), hybrid("XC60 Recharge"), petrol("XC90"), diesel("XC90"), hybrid("XC90 Recharge")),
        make("Great Wall", diesel("Poer"), petrol("Wingle 7")),
        make("Yamaha", petrol("MT-07"), petrol("MT-09"), petrol("Tracer 9"), petrol("XSR700"), petrol("Ténéré 700"), petrol("YZF-R3"), petrol("YZF-R7"), petrol("YZF-R1")),
        make("Kawasaki", petrol("Ninja 400"), petrol("Ninja 650"), petrol("Ninja ZX-6R"), petrol("Z650"), petrol("Z900"), petrol("Versys 650"), petrol("Versys 1000"), petrol("Ninja H2")),
        make("Suzuki", petrol("SV650"), petrol("V-Strom 650"), petrol("V-Strom 1050"), petrol("GSX-S750"), petrol("GSX-S1000"), petrol("Hayabusa"), petrol("GSX-R750")),
        make("Ducati", petrol("Monster"), petrol("Scrambler"), petrol("DesertX"), petrol("Multistrada V4"), petrol("Panigale V2"), petrol("Panigale V4")),
        make("KTM", petrol("390 Duke"), petrol("690 Enduro"), petrol("790 Adventure"), petrol("890 Duke"), petrol("1290 Super Adventure")),
        make("Triumph", petrol("Trident 660"), petrol("Street Triple"), petrol("Speed Twin"), petrol("Bonneville T120"), petrol("Tiger 900"), petrol("Tiger 1200")),
        make("Harley-Davidson", petrol("Nightster"), petrol("Sportster S"), petrol("Low Rider S"), petrol("Street Glide"), petrol("Pan America")),
        make("Aprilia", petrol("RS 660"), petrol("Tuono 660"), petrol("Tuareg 660"), petrol("RSV4")),
        make("CFMoto", petrol("450SR"), petrol("450NK"), petrol("650NK"), petrol("650MT"), petrol("800NK"), petrol("800MT")),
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

    private fun pajeroPetrol(): List<ParamDef> {
        val off = false
        return listOf(
            p("pajeroVoltage", "Напряжение ЭБУ", "В", ParamGroup.ELECTRIC, "2101", "A*18.68/255", header = "7E0", defaultEnabled = off),
            p("pajeroRpm", "Обороты по ДПКВ", "об/мин", ParamGroup.ENGINE, "2101", "C*7968.73/255+B*31.13/255", minBytes = 3, header = "7E0", defaultEnabled = off),
            p("pajeroIdle", "Заданные обороты холостого хода", "об/мин", ParamGroup.ENGINE, "2101", "E*1992.19/255", minBytes = 5, header = "7E0", defaultEnabled = off),
            p("pajeroSpeed", "Скорость ЭБУ", "км/ч", ParamGroup.ENGINE, "2101", "B*2", minBytes = 2, header = "7E0", defaultEnabled = off),
            p("pajeroIntake", "Температура впуска ЭБУ", "°C", ParamGroup.TEMPERATURE, "2102", "A-40", header = "7E0", defaultEnabled = off),
            p("pajeroCoolant", "Температура ОЖ ЭБУ", "°C", ParamGroup.TEMPERATURE, "2102", "B-40", minBytes = 2, header = "7E0", defaultEnabled = off),
            p("pajeroMap", "Давление во впуске ЭБУ", "кПа", ParamGroup.PRESSURE, "2103", "A*126.16/255+B*0.49/255", minBytes = 2, header = "7E0", defaultEnabled = off),
            p("pajeroLoad", "Нагрузка ЭБУ", "%", ParamGroup.ENGINE, "2103", "E*159.38/255", minBytes = 5, header = "7E0", defaultEnabled = off),
            p("pajeroAfs", "Расходомер воздуха", "В", ParamGroup.PRESSURE, "2103", "C*4.98048/255", minBytes = 3, header = "7E0", defaultEnabled = off),
            p("pajeroTps", "Дроссель, главный", "В", ParamGroup.ENGINE, "2104", "A*4.98048/255", header = "7E0", defaultEnabled = off),
            p("pajeroTpsSub", "Дроссель, вторичный", "В", ParamGroup.ENGINE, "2104", "B*4.98048/255", minBytes = 2, header = "7E0", defaultEnabled = off),
            p("pajeroTpsTarget", "Заданный дроссель", "В", ParamGroup.ENGINE, "2104", "C*4.98048/255", minBytes = 3, header = "7E0", defaultEnabled = off),
            p("pajeroAps", "Педаль газа, главный", "В", ParamGroup.ENGINE, "2104", "D*4.98048/255", minBytes = 4, header = "7E0", defaultEnabled = off),
            p("pajeroApsSub", "Педаль газа, вторичный", "В", ParamGroup.ENGINE, "2104", "E*4.98048/255", minBytes = 5, header = "7E0", defaultEnabled = off),
            p("pajeroTiming", "Угол опережения ЭБУ", "°", ParamGroup.ENGINE, "2105", "A-20", header = "7E0", defaultEnabled = off),
            p("pajeroInjector", "Длительность впрыска", "мс", ParamGroup.FUEL, "2105", "B*65.28/255", minBytes = 2, header = "7E0", defaultEnabled = off),
            p("pajeroIscOff", "Холостой ход, кондиционер выкл", "шаг", ParamGroup.ENGINE, "2105", "D-128", minBytes = 4, header = "7E0", defaultEnabled = off),
            p("pajeroIscOn", "Холостой ход, кондиционер вкл", "шаг", ParamGroup.ENGINE, "2105", "E-128", minBytes = 5, header = "7E0", defaultEnabled = off),
            p("pajeroStft1", "Краткосрочная коррекция 1 ЭБУ", "%", ParamGroup.FUEL, "2107", "B*99.45/255-49.92", minBytes = 2, header = "7E0", defaultEnabled = off),
            p("pajeroLtft1", "Долгосрочная коррекция 1 ЭБУ", "%", ParamGroup.FUEL, "2107", "C*99.45/255-49.92", minBytes = 3, header = "7E0", defaultEnabled = off),
            p("pajeroStft2", "Краткосрочная коррекция 2 ЭБУ", "%", ParamGroup.FUEL, "2107", "D*99.45/255-49.92", minBytes = 4, header = "7E0", defaultEnabled = off),
            p("pajeroLtft2", "Долгосрочная коррекция 2 ЭБУ", "%", ParamGroup.FUEL, "2107", "E*99.45/255-49.92", minBytes = 5, header = "7E0", defaultEnabled = off),
            p("pajeroKnock", "Замедление по детонации", "°", ParamGroup.ENGINE, "2108", "B*89.65/255", minBytes = 2, header = "7E0", defaultEnabled = off),
            p("pajeroKnockLearn", "Обученное замедление детонации", "%", ParamGroup.ENGINE, "2108", "C*100/255", minBytes = 3, header = "7E0", defaultEnabled = off),
            p("pajeroEvap", "Продувка адсорбера ЭБУ", "%", ParamGroup.FUEL, "210F", "A*100/255", header = "7E0", defaultEnabled = off),
            p("pajeroEtvTarget", "Задание привода дросселя", "В", ParamGroup.ENGINE, "2112", "A*79.69/255+B*0.31/255", minBytes = 2, header = "7E0", defaultEnabled = off),
            p("pajeroEtv", "Привод дросселя", "%", ParamGroup.ENGINE, "2112", "C*100/255", minBytes = 3, header = "7E0", defaultEnabled = off),
            p("pajeroCalcLoad", "Расчётная нагрузка ЭБУ", "%", ParamGroup.ENGINE, "211A", "A*100/255", header = "7E0", defaultEnabled = off),
            p("pajeroAbsLoad", "Абсолютная нагрузка ЭБУ", "%", ParamGroup.ENGINE, "211A", "B*100/255", minBytes = 2, header = "7E0", defaultEnabled = off),
            p("pajeroAtRpm", "Обороты для АКПП", "об/мин", ParamGroup.ENGINE, "2101", "A*128+B*0.5", minBytes = 2, header = "7E1", defaultEnabled = off),
            p("pajeroAtPedal", "Педаль для АКПП", "В", ParamGroup.ENGINE, "2101", "C*4.98048/255", minBytes = 3, header = "7E1", defaultEnabled = off),
            p("pajeroAtInput", "Обороты входного вала", "об/мин", ParamGroup.ENGINE, "2102", "B*128+C*0.5", minBytes = 3, header = "7E1", defaultEnabled = off),
            p("pajeroAtOutput", "Обороты выходного вала", "об/мин", ParamGroup.ENGINE, "2102", "D*128+E*0.5", minBytes = 5, header = "7E1", defaultEnabled = off),
            p("atfTemp", "Температура масла АКПП", "°C", ParamGroup.TEMPERATURE, "2102", "F-40", minBytes = 6, header = "7E1", defaultEnabled = off),
            p("pajeroAtSpeed", "Скорость АКПП", "км/ч", ParamGroup.ENGINE, "2102", "H*714/255", minBytes = 8, header = "7E1", defaultEnabled = off),
            p("pajeroAtSlip", "Проскальзывание гидротрансформатора", "об/мин", ParamGroup.ENGINE, "2102", "I-51", minBytes = 9, header = "7E1", defaultEnabled = off),
            p("pajeroLockup", "Блокировка гидротрансформатора", "%", ParamGroup.ENGINE, "2103", "100-(A*100/255)", header = "7E1", defaultEnabled = off),
            p("pajeroShiftDown", "Соленоид понижающей передачи", "%", ParamGroup.ENGINE, "2103", "100-(B*100/255)", minBytes = 2, header = "7E1", defaultEnabled = off),
            p("pajeroShiftUp", "Соленоид повышающей передачи", "%", ParamGroup.ENGINE, "2103", "100-(D*100/255)", minBytes = 4, header = "7E1", defaultEnabled = off),
            p("pajeroFuelLitres", "Топливо в баке", "л", ParamGroup.FUEL, "21A3", "(C-14)*0.88", minBytes = 3, header = "79E", defaultEnabled = off),
            p("pajeroOdometer", "Пробег", "км", ParamGroup.ENGINE, "21AD", "A+B*256+C*65536", minBytes = 3, header = "79E", defaultEnabled = off),
        )
    }

    private fun pajeroDiesel(): List<ParamDef> = listOf(
        p("atfTemp", "Температура масла АКПП", "°C", ParamGroup.TEMPERATURE, "2102", "F-50", minBytes = 6, header = "7E1", trains = diesel, defaultEnabled = false),
    )

    private fun make(name: String, vararg models: VehicleModel) = VehicleMake(name, models.toList())
    private fun petrol(name: String, extras: List<ParamDef> = emptyList()) = VehicleModel(name, Powertrain.PETROL, extras)
    private fun diesel(name: String, extras: List<ParamDef> = emptyList()) = VehicleModel(name, Powertrain.DIESEL, extras)
    private fun hybrid(name: String) = VehicleModel(name, Powertrain.HYBRID)
    private fun electric(name: String) = VehicleModel(name, Powertrain.ELECTRIC)
}
