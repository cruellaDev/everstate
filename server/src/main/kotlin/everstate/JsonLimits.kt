package everstate

import com.fasterxml.jackson.core.StreamReadConstraints
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.ProblemDetail

@Configuration
class JsonLimits {
    @Bean
    fun boundedJson(): Jackson2ObjectMapperBuilderCustomizer =
        Jackson2ObjectMapperBuilderCustomizer { builder ->
            builder.postConfigurer { mapper ->
                mapper.configOverride(ProblemDetail::class.java)
                    .setIgnorals(JsonIgnoreProperties.Value.forIgnoredProperties("instance"))
                mapper.enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                mapper.factory.setStreamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(100).maxNumberLength(256).maxStringLength(65536).build())
                mapper.factory.enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            }
        }
}
