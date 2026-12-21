package su.lpkm.signalbweb.repo

import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import su.lpkm.signalbweb.domain.Administrator
import su.lpkm.signalbweb.domain.AlertEvent
import su.lpkm.signalbweb.domain.AlertRule
import su.lpkm.signalbweb.domain.Dashboard
import su.lpkm.signalbweb.domain.DeviceUploadSettings
import su.lpkm.signalbweb.domain.Organization
import su.lpkm.signalbweb.domain.RecoveryCode
import su.lpkm.signalbweb.domain.RegistrationCode
import su.lpkm.signalbweb.domain.TelegramContact
import su.lpkm.signalbweb.domain.TelemetrySample
import su.lpkm.signalbweb.domain.Vehicle
import java.time.Instant

interface AdministratorRepository : JpaRepository<Administrator, Long> {
    fun findByTelegramId(telegramId: Long): Administrator?
    fun findByTelegramUsernameIgnoreCase(telegramUsername: String): Administrator?
    fun findByLoginNameIgnoreCase(loginName: String): Administrator?
}

interface RegistrationCodeRepository : JpaRepository<RegistrationCode, Long> {
    fun findByCode(code: String): RegistrationCode?
    fun findAllByOrderByCreatedAtDesc(): List<RegistrationCode>
    fun findAllByUsedFalse(): List<RegistrationCode>
    fun findFirstByTelegramIdAndUsedFalseOrderByCreatedAtDesc(telegramId: Long): RegistrationCode?
}

interface RecoveryCodeRepository : JpaRepository<RecoveryCode, Long> {
    fun findByCode(code: String): RecoveryCode?
}

interface TelegramContactRepository : JpaRepository<TelegramContact, Long> {
    fun findFirstByUsernameIgnoreCase(username: String): TelegramContact?
}

interface OrganizationRepository : JpaRepository<Organization, Long> {
    fun findByAdminsId(adminId: Long): List<Organization>
}

interface VehicleRepository : JpaRepository<Vehicle, Long> {
    fun findByOrganizationId(organizationId: Long): List<Vehicle>
    fun findByAutoLoginIgnoreCase(autoLogin: String): Vehicle?
    fun findByOrganizationIdAndPlateIgnoreCase(organizationId: Long, plate: String): Vehicle?
}

interface DeviceUploadSettingsRepository : JpaRepository<DeviceUploadSettings, Long>

interface TelemetrySampleRepository : JpaRepository<TelemetrySample, Long> {
    fun findByVehicleIdAndRecordedAtBetweenOrderByRecordedAtAsc(
        vehicleId: Long,
        from: Instant,
        to: Instant,
    ): List<TelemetrySample>

    fun findFirstByVehicleIdOrderByRecordedAtDesc(vehicleId: Long): TelemetrySample?

    fun findFirstByVehicleIdAndRecordedAtBeforeOrderByRecordedAtDesc(
        vehicleId: Long,
        recordedAt: Instant,
    ): TelemetrySample?

    fun findFirstByVehicleIdAndRecordedAtAfterOrderByRecordedAtAsc(
        vehicleId: Long,
        recordedAt: Instant,
    ): TelemetrySample?

    @Query(
        """
        select s from TelemetrySample s
        where s.vehicle.id = :vehicleId
          and s.recordedAt < :recordedAt
          and (
            s.speed is not null or s.rpm is not null or s.coolantTemp is not null
            or s.intakeTemp is not null or s.ambientTemp is not null or s.oilTemp is not null
            or s.throttle is not null or s.pedal is not null or s.fuelLevel is not null
            or s.engineLoad is not null or s.absLoad is not null or s.map is not null
            or s.barometric is not null or s.maf is not null or s.fuelRate is not null
            or s.timingAdvance is not null or s.runtime is not null or s.voltage is not null
            or (s.extraJson is not null and s.extraJson <> '' and s.extraJson <> '{}')
          )
        order by s.recordedAt desc
        """,
    )
    fun findObdReadingsBefore(
        @Param("vehicleId") vehicleId: Long,
        @Param("recordedAt") recordedAt: Instant,
        pageable: Pageable,
    ): List<TelemetrySample>

    @Query(
        """
        select s from TelemetrySample s
        where s.vehicle.id = :vehicleId
          and s.recordedAt > :recordedAt
          and (
            s.speed is not null or s.rpm is not null or s.coolantTemp is not null
            or s.intakeTemp is not null or s.ambientTemp is not null or s.oilTemp is not null
            or s.throttle is not null or s.pedal is not null or s.fuelLevel is not null
            or s.engineLoad is not null or s.absLoad is not null or s.map is not null
            or s.barometric is not null or s.maf is not null or s.fuelRate is not null
            or s.timingAdvance is not null or s.runtime is not null or s.voltage is not null
            or (s.extraJson is not null and s.extraJson <> '' and s.extraJson <> '{}')
          )
        order by s.recordedAt asc
        """,
    )
    fun findObdReadingsAfter(
        @Param("vehicleId") vehicleId: Long,
        @Param("recordedAt") recordedAt: Instant,
        pageable: Pageable,
    ): List<TelemetrySample>

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from TelemetrySample s where s.vehicle.id = :vehicleId")
    fun deleteByVehicleId(@Param("vehicleId") vehicleId: Long)
}

interface DashboardRepository : JpaRepository<Dashboard, Long> {
    fun findByOrganizationIdOrderByNameAsc(organizationId: Long): List<Dashboard>
    fun findByOrganizationIdAndNameIgnoreCase(organizationId: Long, name: String): Dashboard?

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Dashboard d where d.organization.id = :organizationId")
    fun deleteByOrganizationId(@Param("organizationId") organizationId: Long)
}

interface AlertRuleRepository : JpaRepository<AlertRule, Long> {
    fun findByVehicleId(vehicleId: Long): List<AlertRule>
    fun findByVehicleIdAndEnabledTrue(vehicleId: Long): List<AlertRule>
    fun findByVehicleIdAndMetric(vehicleId: Long, metric: String): AlertRule?

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AlertRule r where r.vehicle.id = :vehicleId")
    fun deleteByVehicleId(@Param("vehicleId") vehicleId: Long)
}

interface AlertEventRepository : JpaRepository<AlertEvent, Long> {
    fun findByVehicleOrganizationIdAndHappenedAtBetweenOrderByHappenedAtDesc(
        organizationId: Long,
        from: Instant,
        to: Instant,
    ): List<AlertEvent>

    fun findByVehicleIdAndHappenedAtBetweenOrderByHappenedAtDesc(
        vehicleId: Long,
        from: Instant,
        to: Instant,
        pageable: Pageable,
    ): List<AlertEvent>

    fun findFirstByRuleIdOrderByHappenedAtDesc(ruleId: Long): AlertEvent?

    fun findTop100ByOrderByHappenedAtDesc(): List<AlertEvent>

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AlertEvent e where e.vehicle.id = :vehicleId")
    fun deleteByVehicleId(@Param("vehicleId") vehicleId: Long)

    @Modifying(flushAutomatically = true)
    @Query("update AlertEvent e set e.rule = null where e.rule.id = :ruleId")
    fun detachRule(@Param("ruleId") ruleId: Long)
}
