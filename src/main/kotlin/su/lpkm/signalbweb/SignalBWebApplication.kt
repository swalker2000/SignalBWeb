package su.lpkm.signalbweb

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.runApplication
import su.lpkm.signalbweb.config.SignalbProperties
import su.lpkm.signalbweb.config.TelegramProperties

@SpringBootApplication
@EnableConfigurationProperties(SignalbProperties::class, TelegramProperties::class)
class SignalBWebApplication

fun main(args: Array<String>) {
    runApplication<SignalBWebApplication>(*args)
}
