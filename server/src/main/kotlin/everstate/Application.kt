package everstate

import org.flywaydb.core.Flyway
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class Application

fun main(args: Array<String>) {
    if (args.contentEquals(arrayOf("migrate"))) {
        fun required(name: String): String = requireNotNull(System.getenv(name))
            .also { require(it.isNotBlank()) { "$name must not be blank" } }
        Flyway.configure()
            .dataSource(required("DATABASE_URL"), required("DATABASE_USER"), required("DATABASE_PASSWORD"))
            .load().migrate()
        return
    }
    runApplication<Application>(*args)
}
