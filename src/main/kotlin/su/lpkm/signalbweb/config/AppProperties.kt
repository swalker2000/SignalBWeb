package su.lpkm.signalbweb.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "signalb")
class SignalbProperties {
    var sessionSecret: String = "dev-only-session-secret-change-me"
    var devLogin: Boolean = true
    var devLoginCode: String = "signalb-dev"
    var superLogin: String = ""
    var superPassword: String = ""
    var publicUrl: String = "http://localhost:6070"
    var androidApk: String = "artifacts/signalb.apk"
}

@ConfigurationProperties(prefix = "telegram")
class TelegramProperties {
    var enabled: Boolean = true
    var botToken: String = ""
    var botUsername: String = ""
    var apiBase: String = "https://api.telegram.org"
}
