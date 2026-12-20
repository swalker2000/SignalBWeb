package su.lpkm.signalbweb.service

import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import su.lpkm.signalbweb.domain.Administrator
import su.lpkm.signalbweb.domain.Organization
import su.lpkm.signalbweb.repo.AdministratorRepository
import su.lpkm.signalbweb.repo.OrganizationRepository
import su.lpkm.signalbweb.repo.VehicleRepository
import su.lpkm.signalbweb.web.ApiException

@Service
class DirectoryService(
    private val organizations: OrganizationRepository,
    private val administrators: AdministratorRepository,
    private val vehicles: VehicleRepository,
    @Lazy private val fleet: FleetService,
    @Lazy private val dashboards: DashboardService,
) {
    @Transactional(readOnly = true)
    fun organizationsOf(admin: Administrator): List<Map<String, Any?>> =
        organizations.findByAdminsId(admin.id).sortedBy { it.name.lowercase() }.map { organizationDto(it, admin) }

    @Transactional
    fun createOrganization(admin: Administrator, name: String): Map<String, Any?> {
        val organization = Organization(name = required(name, "Название организации"), owner = admin)
        organization.admins.add(admin)
        return organizationDto(organizations.save(organization), admin)
    }

    @Transactional
    fun updateOrganization(admin: Administrator, organizationId: Long, name: String): Map<String, Any?> {
        val organization = requireOrganization(admin, organizationId)
        organization.name = required(name, "Название организации")
        return organizationDto(organization, admin)
    }

    @Transactional
    fun deleteOrganization(admin: Administrator, organizationId: Long) {
        val organization = requireOwner(admin, organizationId)
        dashboards.deleteByOrganization(organizationId)
        vehicles.findByOrganizationId(organizationId).forEach { fleet.deleteVehicleInternal(it) }
        organization.admins.clear()
        organizations.saveAndFlush(organization)
        organizations.delete(organization)
    }

    @Transactional
    fun addAdministrator(admin: Administrator, organizationId: Long, login: String): Map<String, Any?> {
        val organization = requireOwner(admin, organizationId)
        val normalized = login.trim().lowercase()
        if (normalized.isEmpty()) throw ApiException(400, "Укажите логин администратора")
        val other = administrators.findByLoginNameIgnoreCase(normalized)
            ?: throw ApiException(404, "Администратор с логином $normalized не найден")
        organization.admins.add(other)
        return organizationDto(organization, admin)
    }

    @Transactional
    fun removeAdministrator(admin: Administrator, organizationId: Long, administratorId: Long): Map<String, Any?> {
        val organization = requireOwner(admin, organizationId)
        if (organization.owner?.id == administratorId) {
            throw ApiException(409, "Владельца нельзя удалить. Сначала передайте владение.")
        }
        organization.admins.removeIf { it.id == administratorId }
        return organizationDto(organization, admin)
    }

    @Transactional
    fun transferOwnership(admin: Administrator, organizationId: Long, login: String): Map<String, Any?> {
        val organization = requireOwner(admin, organizationId)
        val normalized = login.trim().lowercase()
        val next = administrators.findByLoginNameIgnoreCase(normalized)
            ?: throw ApiException(404, "Администратор с логином $normalized не найден")
        organization.admins.add(next)
        organization.owner = next
        return organizationDto(organization, admin)
    }

    @Transactional(readOnly = true)
    fun requireOrganization(admin: Administrator, organizationId: Long): Organization {
        val organization = organizations.findById(organizationId).orElseThrow { ApiException(404, "Организация не найдена") }
        if (organization.admins.none { it.id == admin.id }) throw ApiException(403, "Нет доступа к организации")
        organization.owner?.displayName
        organization.admins.size
        return organization
    }

    @Transactional(readOnly = true)
    fun requireOwner(admin: Administrator, organizationId: Long): Organization {
        val organization = requireOrganization(admin, organizationId)
        if (organization.owner?.id != admin.id) throw ApiException(403, "Это может сделать только владелец организации")
        return organization
    }

    private fun organizationDto(organization: Organization, admin: Administrator) = mapOf(
        "id" to organization.id,
        "name" to organization.name,
        "createdAt" to organization.createdAt.toString(),
        "ownerId" to organization.owner?.id,
        "ownerLogin" to organization.owner?.loginName,
        "ownerName" to organization.owner?.displayName,
        "owned" to (organization.owner?.id == admin.id),
        "admins" to organization.admins.map {
            mapOf(
                "id" to it.id,
                "username" to it.telegramUsername,
                "login" to it.loginName,
                "displayName" to it.displayName,
            )
        },
    )

    private fun required(value: String, label: String): String {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) throw ApiException(400, "Укажите $label")
        return trimmed
    }
}
