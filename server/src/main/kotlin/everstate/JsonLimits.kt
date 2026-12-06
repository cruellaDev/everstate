package everstate

import tools.jackson.core.StreamReadConstraints
import tools.jackson.core.StreamReadFeature
import tools.jackson.databind.cfg.EnumFeature
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer
import org.springframework.boot.jackson.autoconfigure.JsonFactoryBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.ProblemDetail

@Configuration
class JsonLimits {
    @Bean
    fun boundedJson(): JsonMapperBuilderCustomizer =
        JsonMapperBuilderCustomizer { builder ->
            builder.withConfigOverride(ProblemDetail::class.java) { override ->
                override.setIgnorals(JsonIgnoreProperties.Value.forIgnoredProperties("instance"))
            }
            builder.enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            builder.enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        }

    @Bean
    fun boundedJsonFactory(): JsonFactoryBuilderCustomizer =
        JsonFactoryBuilderCustomizer { builder ->
            builder.streamReadConstraints(StreamReadConstraints.builder()
                .maxNestingDepth(100).maxNumberLength(256).maxStringLength(65536).build())
        }
}
