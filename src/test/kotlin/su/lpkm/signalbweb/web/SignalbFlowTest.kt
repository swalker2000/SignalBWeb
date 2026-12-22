package su.lpkm.signalbweb.web

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class SignalbFlowTest {
    @Autowired
    lateinit var mvc: MockMvc

    @Test
    fun `landing describes telemetry and a vehicle can store a sample and raise an alert`() {
        val index = mvc.perform(get("/index.html")).andExpect(status().isOk).andReturn().response.contentAsByteArray
        val page = String(index, Charsets.UTF_8)
        assertTrue(page.contains("Машина в рейсе"))
        assertTrue(page.contains("Администратору"))
        assertTrue(page.contains("Пикап") || page.contains("пикап") || page.contains("hero.png"))
        mvc.perform(get("/api/public/config"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.telegramBot").value("signalb_monitor_bot"))
        val cabinet = String(
            mvc.perform(get("/app.html")).andExpect(status().isOk).andReturn().response.contentAsByteArray,
            Charsets.UTF_8,
        )
        assertTrue(cabinet.contains("Приложение"))
        mvc.perform(get("/api/android")).andExpect(status().isUnauthorized)
        mvc.perform(get("/api/android/apk")).andExpect(status().isUnauthorized)
        val register = String(
            mvc.perform(get("/register.html")).andExpect(status().isOk).andReturn().response.contentAsByteArray,
            Charsets.UTF_8,
        )
        assertTrue(register.contains("bot-hint"))

        val login = mvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"code":"test-code"}"""),
        ).andExpect(status().isOk).andReturn()
        val cookie = login.response.getCookie("signalb_session") ?: error("нет cookie сессии")
        mvc.perform(get("/api/android").cookie(cookie))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.ready").value(false))
            .andExpect(jsonPath("$.message").value("Ведутся работы. Попробуйте через 40 минут"))
        mvc.perform(get("/api/android/apk").cookie(cookie))
            .andExpect(status().isNotFound)

        val organizationId = idOf(
            mvc.perform(
                post("/api/organizations").cookie(cookie).contentType(MediaType.APPLICATION_JSON)
                    .content("""{"name":"Автопарк"}"""),
            ).andExpect(status().isOk).andReturn().response.contentAsString,
        )
        val vehicleId = idOf(
            mvc.perform(
                post("/api/vehicles").cookie(cookie).contentType(MediaType.APPLICATION_JSON)
                    .content("""{"organizationId":$organizationId,"brand":"УАЗ","model":"Патриот","plate":"A123BC77","autoLogin":"uaz-1"}"""),
            ).andExpect(status().isOk).andExpect(jsonPath("$.id").isNumber)
            .andExpect(jsonPath("$.model").value("Патриот"))
            .andExpect(jsonPath("$.params").isArray)
            .andReturn().response.contentAsString,
        )
        mvc.perform(
            post("/api/vehicles/$vehicleId/rules").cookie(cookie).contentType(MediaType.APPLICATION_JSON)
                .content("""{"metric":"speed","threshold":90,"enabled":true}"""),
        ).andExpect(status().isOk)

        val device = mvc.perform(
            post("/api/device/auth")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"login":"local","password":"test-code"}"""),
        ).andExpect(status().isOk).andReturn().response.contentAsString
        val token = Regex(""""token"\s*:\s*"([^"]+)"""").find(device)?.groupValues?.get(1)
            ?: error("нет токена устройства")

        mvc.perform(
            get("/api/device/vehicles/by-login/uaz-1").header("Authorization", "Bearer $token"),
        ).andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(vehicleId.toInt()))
            .andExpect(jsonPath("$.brand").value("УАЗ"))
            .andExpect(jsonPath("$.model").value("Патриот"))
            .andExpect(jsonPath("$.parameters").isArray)
            .andExpect(jsonPath("$.uploadBatchSize").value(40))
            .andExpect(jsonPath("$.uploadIntervalSeconds").value(300))

        mvc.perform(
            post("/api/device/telemetry").header("Authorization", "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """{"vehicleId":$vehicleId,"obdAvailable":true,"latitude":55.75,"longitude":37.62,"samples":[{"speed":70,"rpm":1800,"coolantTemp":88,"ambientTemp":24,"latitude":55.75,"longitude":37.62},{"speed":110,"rpm":3200,"coolantTemp":91,"ambientTemp":25,"latitude":55.751,"longitude":37.621}]}""",
                ),
        ).andExpect(status().isOk).andExpect(jsonPath("$.stored").value(2))

        mvc.perform(get("/api/vehicles/$vehicleId/series?metric=speed").cookie(cookie))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.points.length()").value(2))
            .andExpect(jsonPath("$.off").isArray)

        val gapFrom = java.time.Instant.now().minusSeconds(20 * 60)
        val gapTo = java.time.Instant.now().plusSeconds(60)
        mvc.perform(
            get("/api/vehicles/$vehicleId/series?metric=speed&from=$gapFrom&to=$gapTo").cookie(cookie),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.off.length()").value(1))

        mvc.perform(get("/api/vehicles/$vehicleId/series?metric=ambientTemp").cookie(cookie))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.points.length()").value(2))
            .andExpect(jsonPath("$.points[1].v").value(25.0))

        mvc.perform(get("/api/vehicles/$vehicleId/track").cookie(cookie))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.points.length()").value(2))
            .andExpect(jsonPath("$.points[0].latitude").value(55.75))
            .andExpect(jsonPath("$.points[1].longitude").value(37.621))

        mvc.perform(get("/api/alerts?organizationId=$organizationId").cookie(cookie))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.vehicles.length()").value(1))

        mvc.perform(get("/api/vehicles?organizationId=$organizationId").cookie(cookie))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].latitude").value(55.751))
            .andExpect(jsonPath("$[0].longitude").value(37.621))

        val obdStart = java.time.Instant.parse("2026-12-19T10:00:00Z")
        val gpsOnly = (1..12).joinToString(",") { minute ->
            val at = obdStart.plusSeconds(minute * 60L)
            """{"recordedAt":"$at","obdAvailable":false,"latitude":55.76,"longitude":37.63}"""
        }
        val obdEnd = obdStart.plusSeconds(13 * 60)
        mvc.perform(
            post("/api/device/telemetry").header("Authorization", "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """{"vehicleId":$vehicleId,"obdAvailable":false,"samples":[{"recordedAt":"$obdStart","speed":40,"rpm":900,"obdAvailable":true,"latitude":55.75,"longitude":37.62},$gpsOnly,{"recordedAt":"$obdEnd","speed":42,"rpm":910,"obdAvailable":true,"latitude":55.77,"longitude":37.64}]}""",
                ),
        ).andExpect(status().isOk).andExpect(jsonPath("$.stored").value(14))

        val gpsGapFrom = obdStart.minusSeconds(60)
        val gpsGapTo = obdEnd.plusSeconds(60)
        mvc.perform(
            get("/api/vehicles/$vehicleId/series?metric=rpm&from=$gpsGapFrom&to=$gpsGapTo").cookie(cookie),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.points.length()").value(2))
            .andExpect(jsonPath("$.off.length()").value(1))
            .andExpect(jsonPath("$.off[0].from").value(obdStart.plusSeconds(3 * 60).toString()))
            .andExpect(jsonPath("$.off[0].to").value(obdEnd.toString()))

        val dashboardId = idOf(
            mvc.perform(
                post("/api/organizations/$organizationId/dashboards").cookie(cookie)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"name":"Рейс"}"""),
            ).andExpect(status().isOk)
                .andExpect(jsonPath("$.name").value("Рейс"))
                .andReturn().response.contentAsString,
        )
        mvc.perform(
            post("/api/organizations/$organizationId/dashboards").cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"рейс"}"""),
        ).andExpect(status().isConflict)
        mvc.perform(
            put("/api/dashboards/$dashboardId")
                .cookie(cookie)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"widgets":[{"type":"chart","vehicleId":$vehicleId,"metric":"speed","xAxis":"distance"},{"type":"map","vehicleId":$vehicleId}]}"""),
        ).andExpect(status().isOk)
            .andExpect(jsonPath("$.widgets.length()").value(2))
            .andExpect(jsonPath("$.widgets[0].xAxis").value("distance"))
        mvc.perform(get("/api/organizations/$organizationId/dashboards").cookie(cookie))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(1))
        mvc.perform(
            delete("/api/vehicles/$vehicleId").cookie(cookie),
        ).andExpect(status().isOk)
        mvc.perform(get("/api/dashboards/$dashboardId").cookie(cookie))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.widgets.length()").value(0))
    }

    @Test
    fun `superadmin issues a registration code`() {
        mvc.perform(get("/api/super/codes")).andExpect(status().isUnauthorized)
        val session = mvc.perform(
            post("/api/super/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"login":"super","password":"super-pass"}"""),
        ).andExpect(status().isOk).andReturn().response.getCookie("signalb_super")
            ?: error("нет cookie суперадмина")
        val unused = mvc.perform(post("/api/super/codes").cookie(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").isString)
            .andReturn().response.contentAsString
        val used = mvc.perform(post("/api/super/codes").cookie(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").isString)
            .andReturn().response.contentAsString
        val usedCode = Regex(""""code"\s*:\s*"([^"]+)"""").find(used)?.groupValues?.get(1)
            ?: error("нет использованного кода")
        mvc.perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"code":"$usedCode","name":"Иван","login":"ivan-super","password":"password1","passwordAgain":"password1"}"""),
        ).andExpect(status().isOk)
        mvc.perform(delete("/api/super/codes/unused").cookie(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.deleted").value(1))
        val leftover = mvc.perform(get("/api/super/codes").cookie(session))
            .andExpect(status().isOk)
            .andReturn().response.contentAsString
        assertTrue(leftover.contains(usedCode))
        val unusedCode = Regex(""""code"\s*:\s*"([^"]+)"""").find(unused)?.groupValues?.get(1)
            ?: error("нет неиспользуемого кода")
        assertTrue(!leftover.contains(unusedCode))

        mvc.perform(get("/api/super/device-upload").cookie(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.uploadBatchSize").value(40))
            .andExpect(jsonPath("$.uploadIntervalSeconds").value(300))
        mvc.perform(
            put("/api/super/device-upload").cookie(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"uploadBatchSize":25,"uploadIntervalSeconds":120}"""),
        ).andExpect(status().isOk)
            .andExpect(jsonPath("$.uploadBatchSize").value(25))
            .andExpect(jsonPath("$.uploadIntervalSeconds").value(120))
        mvc.perform(
            put("/api/super/device-upload").cookie(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"uploadBatchSize":40,"uploadIntervalSeconds":300}"""),
        ).andExpect(status().isOk)
    }

    private fun idOf(json: String): Long =
        Regex(""""id"\s*:\s*(\d+)""").find(json)?.groupValues?.get(1)?.toLong()
            ?: error("нет id в $json")
}
