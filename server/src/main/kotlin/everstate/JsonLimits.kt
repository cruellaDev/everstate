package everstate

import com.fasterxml.jackson.core.StreamReadConstraints
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.databind.DeserializationFeature
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class JsonLimits {
    @Bean
    fun boundedJson(): Jackson2ObjectMapperBuilderCustomizer =
        Jackson2ObjectMapperBuilderCustomizer { builder ->
            builder.postConfigurer { mapper ->
                mapper.enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                mapper.factory.setStreamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(100).maxNumberLength(256).maxStringLength(65536).build())
                mapper.factory.enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            }
        }
}
