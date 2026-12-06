package everstate

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ApplicationContext
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.http.MediaType
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.util.ReflectionTestUtils
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.*
import org.springframework.web.bind.annotation.ResponseBody
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler
import org.springframework.web.servlet.view.UrlBasedViewResolver
import org.springframework.web.servlet.view.xslt.XsltView
import org.springframework.web.servlet.view.xslt.XsltViewResolver
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import java.lang.reflect.GenericArrayType
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.TypeVariable
import java.lang.reflect.WildcardType

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class SpringMvcExposureTest {
    companion object {
        @Container @JvmStatic
        val postgres = PostgreSQLContainer<Nothing>(DockerImageName.parse(
            "postgres:17-alpine@sha256:f9cf3e1f0066f0eb0c48707d864f0ac5941e9ff454a072077d97a4d278d07d73")
            .asCompatibleSubstituteFor("postgres"))

        @DynamicPropertySource @JvmStatic
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
        }
    }

    @Autowired lateinit var context: ApplicationContext
    @Autowired lateinit var mvc: MockMvc

    private val viewAndStreamingTypes = setOf(
        "org.springframework.web.servlet.ModelAndView",
        "org.springframework.web.servlet.View",
        "org.springframework.web.servlet.view.FragmentsRendering",
        "org.springframework.web.servlet.mvc.method.annotation.SseEmitter",
        "org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter",
        "org.reactivestreams.Publisher"
    )

    private fun exposedTypes(type: Type, visited: MutableSet<Type> = mutableSetOf()): Set<String> {
        if (!visited.add(type)) return emptySet()
        return when (type) {
            is ParameterizedType -> exposedTypes(type.rawType, visited) +
                type.actualTypeArguments.flatMap { exposedTypes(it, visited) }
            is GenericArrayType -> exposedTypes(type.genericComponentType, visited)
            is WildcardType -> (type.upperBounds + type.lowerBounds).flatMap { exposedTypes(it, visited) }.toSet()
            is TypeVariable<*> -> type.bounds.flatMap { exposedTypes(it, visited) }.toSet()
            is Class<*> -> setOf(type.name) +
                listOfNotNull(type.genericSuperclass, type.componentType).flatMap { exposedTypes(it, visited) } +
                type.genericInterfaces.flatMap { exposedTypes(it, visited) }
            else -> emptySet()
        }
    }

    @Test fun applicationMappingsOnlyProduceResponseBodiesWithoutViewsOrStreaming() {
        val mappings = context.getBeansOfType(RequestMappingHandlerMapping::class.java).values
            .flatMap { it.handlerMethods.entries }
        assertTrue(mappings.isNotEmpty())
        for ((mapping, handler) in mappings) {
            assertTrue(AnnotatedElementUtils.hasAnnotation(handler.beanType, ResponseBody::class.java) ||
                AnnotatedElementUtils.hasAnnotation(handler.method, ResponseBody::class.java), handler.toString())
            assertTrue(exposedTypes(handler.method.genericReturnType).intersect(viewAndStreamingTypes).isEmpty(),
                "View or streaming return type on $handler")
            assertFalse(mapping.producesCondition.producibleMediaTypes.any {
                it.isCompatibleWith(MediaType.TEXT_EVENT_STREAM)
            }, "Event-stream mapping on $handler")
        }
    }

    @Test fun xsltViewsAndResolversAreNotConfigured() {
        assertTrue(context.getBeansOfType(XsltView::class.java).isEmpty())
        assertTrue(context.getBeansOfType(XsltViewResolver::class.java).isEmpty())
        for ((name, resolver) in context.getBeansOfType(UrlBasedViewResolver::class.java)) {
            val viewClass = ReflectionTestUtils.getField(resolver, "viewClass") as? Class<*>
            assertFalse(viewClass != null && XsltView::class.java.isAssignableFrom(viewClass), name)
        }
    }

    @Test fun defaultStaticResourcesServeDashboardAndUnknownPathsRemainProblems() {
        val staticHandlers = context.getBeansOfType(SimpleUrlHandlerMapping::class.java).values
            .flatMap { it.handlerMap.entries }
            .filter { it.key == "/**" }
            .map { if (it.value is String) context.getBean(it.value as String) else it.value }
        assertTrue(staticHandlers.any { it is ResourceHttpRequestHandler })
        mvc.perform(get("/index.html")).andExpect(status().isOk)
            .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
            .andExpect { assertTrue(it.handler is ResourceHttpRequestHandler) }
        mvc.perform(get("/missing-spring-exposure-resource")).andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.code").value("NOT_FOUND"))
        mvc.perform(get("/v1/journal/installation/one")).andExpect(status().isUnauthorized)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
            .andExpect { assertFalse(it.response.contentType.orEmpty().contains("text/event-stream")) }
    }
}
