package su.lpkm.signalbweb.web

import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import su.lpkm.signalbweb.config.SignalbProperties
import java.io.File

@RestController
class AndroidApkController(
    private val properties: SignalbProperties,
) {
    @GetMapping("/api/android")
    fun status(): Map<String, Any> {
        val ready = apkFile().isFile && apkFile().length() > 0
        return mapOf(
            "ready" to ready,
            "url" to "/api/android/apk",
            "message" to WAIT_MESSAGE,
        )
    }

    @GetMapping("/api/android/apk")
    fun download(response: HttpServletResponse) {
        val file = apkFile()
        if (!file.isFile || file.length() <= 0) {
            response.status = 404
            response.contentType = "text/plain;charset=UTF-8"
            response.writer.write(WAIT_MESSAGE)
            return
        }
        response.contentType = "application/vnd.android.package-archive"
        response.setHeader("Content-Disposition", "attachment; filename=\"signalb.apk\"")
        response.setContentLengthLong(file.length())
        file.inputStream().use { input -> input.copyTo(response.outputStream) }
    }

    private fun apkFile(): File = File(properties.androidApk)

    companion object {
        const val WAIT_MESSAGE = "Ведутся работы. Попробуйте через 40 минут"
    }
}
