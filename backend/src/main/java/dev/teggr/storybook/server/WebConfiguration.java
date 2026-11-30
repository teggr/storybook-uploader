package dev.teggr.storybook.server;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class WebConfiguration implements WebMvcConfigurer {
    private final AppSettings settings;
    public WebConfiguration(AppSettings settings) { this.settings = settings; }

    @Bean
    public JsonMapper jsonMapper() {
        return JsonMapper.builder().disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = settings.web == null ? "classpath:/static/" : settings.web.toUri().toString();
        if (!location.endsWith("/")) location += "/";
        registry.addResourceHandler("/**").addResourceLocations(location).setCachePeriod(0);
    }
}
