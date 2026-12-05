package everstate

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.TransientDataAccessResourceException
import org.springframework.jdbc.CannotGetJdbcConnectionException
import org.springframework.transaction.CannotCreateTransactionException
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController

@TestConfiguration(proxyBeanMethods = false)
@RestController
class ApiErrorFixtures {
    @GetMapping("/v1/test-errors/{failure}")
    fun fail(@PathVariable failure: String): String {
        val secret = "sensitive-db-host password=do-not-disclose SELECT private_data"
        throw when (failure) {
            "connection" -> CannotGetJdbcConnectionException(secret)
            "transient" -> TransientDataAccessResourceException(secret)
            "transaction" -> CannotCreateTransactionException(secret)
            "data" -> DataIntegrityViolationException(secret)
            "argument" -> IllegalArgumentException(secret)
            else -> IllegalStateException(secret)
        }
    }
}
