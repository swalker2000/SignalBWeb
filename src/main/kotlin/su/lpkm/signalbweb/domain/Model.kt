package su.lpkm.signalbweb.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.JoinTable
import jakarta.persistence.ManyToMany
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.Instant

@Entity
@Table(name = "administrators")
class Administrator(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @Column(unique = true)
    var telegramId: Long? = null,
    var telegramUsername: String? = null,
    @Column(unique = true, length = 32)
    var loginName: String? = null,
    @Column(length = 255)
    var passwordHash: String? = null,
    var displayName: String = "",
    var createdAt: Instant = Instant.now(),
)

@Entity
@Table(name = "registration_codes")
class RegistrationCode(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @Column(nullable = false, unique = true, length = 32)
    var code: String = "",
    var createdAt: Instant = Instant.now(),
    var used: Boolean = false,
    var usedAt: Instant? = null,
    var telegramId: Long? = null,
    var telegramUsername: String? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    var administrator: Administrator? = null,
)

@Entity
@Table(name = "recovery_codes")
class RecoveryCode(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @Column(nullable = false, unique = true, length = 32)
    var code: String = "",
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    var administrator: Administrator = Administrator(),
    var expiresAt: Instant = Instant.now(),
    var used: Boolean = false,
)

@Entity
@Table(name = "telegram_contacts")
class TelegramContact(
    @Id
    var telegramId: Long = 0,
    var username: String? = null,
    var displayName: String = "",
    var updatedAt: Instant = Instant.now(),
)

@Entity
@Table(name = "organizations")
class Organization(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    var name: String = "",
    var createdAt: Instant = Instant.now(),
    @ManyToOne(fetch = FetchType.LAZY)
    var owner: Administrator? = null,
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "organization_admin",
        joinColumns = [JoinColumn(name = "organization_id")],
        inverseJoinColumns = [JoinColumn(name = "administrator_id")],
    )
    var admins: MutableSet<Administrator> = mutableSetOf(),
)

@Entity
@Table(
    name = "vehicles",
    uniqueConstraints = [
        UniqueConstraint(columnNames = ["auto_login"]),
        UniqueConstraint(columnNames = ["organization_id", "plate"]),
    ],
)
class Vehicle(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    var organization: Organization = Organization(),
    var brand: String = "",
    var model: String? = "",
    @Column(name = "selected_params", length = 4000)
    var selectedParams: String? = "",
    var plate: String = "",
    @Column(name = "auto_login", nullable = false, unique = true, length = 64)
    var autoLogin: String = "",
    var lastSeenAt: Instant? = null,
    var obdAvailable: Boolean = false,
    var lastLatitude: Double? = null,
    var lastLongitude: Double? = null,
    var createdAt: Instant = Instant.now(),
)

@Entity
@Table(name = "device_upload_settings")
class DeviceUploadSettings(
    @Id
    var id: Long = 1,
    @Column(name = "upload_batch_size", nullable = false)
    var uploadBatchSize: Int = 40,
    @Column(name = "upload_interval_seconds", nullable = false)
    var uploadIntervalSeconds: Int = 300,
)

@Entity
@Table(
    name = "telemetry_samples",
    indexes = [Index(name = "idx_telemetry_vehicle_time", columnList = "vehicle_id, recorded_at")],
)
class TelemetrySample(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    var vehicle: Vehicle = Vehicle(),
    @Column(name = "recorded_at", nullable = false)
    var recordedAt: Instant = Instant.now(),
    var speed: Double? = null,
    var rpm: Double? = null,
    var coolantTemp: Double? = null,
    var intakeTemp: Double? = null,
    var ambientTemp: Double? = null,
    var oilTemp: Double? = null,
    var throttle: Double? = null,
    var pedal: Double? = null,
    var fuelLevel: Double? = null,
    var engineLoad: Double? = null,
    var absLoad: Double? = null,
    @Column(name = "intake_map")
    var map: Double? = null,
    var barometric: Double? = null,
    var maf: Double? = null,
    var fuelRate: Double? = null,
    var timingAdvance: Double? = null,
    var runtime: Double? = null,
    var voltage: Double? = null,
    @Column(name = "extra_json", length = 4000)
    var extraJson: String? = null,
    var latitude: Double? = null,
    var longitude: Double? = null,
    var obdAvailable: Boolean = false,
)

@Entity
@Table(
    name = "alert_rules",
    uniqueConstraints = [UniqueConstraint(columnNames = ["vehicle_id", "metric"])],
)
class AlertRule(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    var vehicle: Vehicle = Vehicle(),
    @Column(nullable = false, length = 64)
    var metric: String = Metric.SPEED.key,
    var threshold: Double = 0.0,
    var enabled: Boolean = true,
)

@Entity
@Table(
    name = "dashboards",
    uniqueConstraints = [UniqueConstraint(columnNames = ["organization_id", "name"])],
)
class Dashboard(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    var organization: Organization = Organization(),
    @Column(nullable = false, length = 80)
    var name: String = "",
    @Column(name = "widgets_json", nullable = false, length = 16000)
    var widgetsJson: String = "[]",
    var createdAt: Instant = Instant.now(),
)

@Entity
@Table(
    name = "alert_events",
    indexes = [Index(name = "idx_alert_time", columnList = "happened_at")],
)
class AlertEvent(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    var vehicle: Vehicle = Vehicle(),
    @ManyToOne(fetch = FetchType.LAZY)
    var rule: AlertRule? = null,
    @Column(nullable = false, length = 64)
    var metric: String = Metric.SPEED.key,
    @Column(name = "measured_value")
    var measuredValue: Double = 0.0,
    var threshold: Double = 0.0,
    @Column(name = "happened_at", nullable = false)
    var happenedAt: Instant = Instant.now(),
)
