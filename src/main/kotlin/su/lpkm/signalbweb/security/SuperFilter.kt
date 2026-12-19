package su.lpkm.signalbweb.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

@Component
class SuperFilter(
    private val superAdmin: SuperAdminService,
) : OncePerRequestFilter() {
    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        val path = request.requestURI
        if (!path.startsWith("/api/super/")) return true
        return path == "/api/super/login" || path == "/api/super/logout"
    }

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        if (!superAdmin.authorized(request)) {
            response.status = 401
            response.contentType = "application/json;charset=UTF-8"
            response.writer.write("""{"error":"Нужен вход суперадмина"}""")
            return
        }
        filterChain.doFilter(request, response)
    }
}
