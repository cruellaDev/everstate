package everstate

import org.springframework.boot.tomcat.TomcatConnectorCustomizer
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory
import org.springframework.boot.web.server.WebServerFactoryCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * TD-23: resource types and ids are opaque strings. Tomcat's default rejects `%2F` and `%5C` (400) or would decode them into
 * path separators; passing them through keeps them inside one segment, which Spring MVC decodes exactly once into the
 * path variable. Raw `\` stays rejected. Structural segments and raw `;` are checked in [HttpHardening].
 */
@Configuration
class TomcatPaths {
    @Bean fun encodedSeparatorsStayInTheirSegment() = WebServerFactoryCustomizer<TomcatServletWebServerFactory> { factory ->
        factory.addConnectorCustomizers(TomcatConnectorCustomizer { connector ->
            connector.encodedSolidusHandling = "passthrough"
            connector.encodedReverseSolidusHandling = "passthrough"
        })
    }
}
