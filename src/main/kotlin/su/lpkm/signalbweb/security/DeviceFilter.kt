package su.lpkm.signalbweb.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

@Component
class DeviceFilter(
    private val sessions: SessionService,
) : OncePerRequestFilter() {
    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        val path = request.requestURI
        return !path.startsWith("/api/device/") || path == "/api/device/auth"
    }

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val header = request.getHeader(HttpHeaders.AUTHORIZATION).orEmpty()
        val token = header.removePrefix("Bearer").trim()
        val administrator = sessions.administratorFromToken(token)
        if (administrator == null) {
            response.status = 401
            response.contentType = "application/json;charset=UTF-8"
            response.writer.write("""{"error":"Нужно войти"}""")
            return
        }
        request.setAttribute(SessionService.ADMIN_ATTR, administrator)
        filterChain.doFilter(request, response)
    }
}
