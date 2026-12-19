package su.lpkm.signalbweb.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

@Component
class SessionFilter(
    private val sessions: SessionService,
) : OncePerRequestFilter() {
    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        val path = request.requestURI
        if (!path.startsWith("/api/")) return true
        return path.startsWith("/api/public/") ||
            path == "/api/auth/login" ||
            path == "/api/auth/register" ||
            path == "/api/auth/recover" ||
            path.startsWith("/api/super/") ||
            path.startsWith("/api/device/")
    }

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val administrator = sessions.administrator(request)
        if (administrator == null && request.requestURI != "/api/auth/logout") {
            response.status = 401
            response.contentType = "application/json;charset=UTF-8"
            response.writer.write("""{"error":"Нужно войти"}""")
            return
        }
        if (administrator != null) {
            request.setAttribute(SessionService.ADMIN_ATTR, administrator)
        }
        filterChain.doFilter(request, response)
    }
}
