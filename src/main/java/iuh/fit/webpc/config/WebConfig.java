package iuh.fit.webpc.config;

import java.nio.file.Path;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.i18n.FixedLocaleResolver;

@Configuration
public class WebConfig implements WebMvcConfigurer {
    @Value("${app.upload-dir:./uploads}") private String uploadDir;
    @Override public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations(Path.of(uploadDir).toAbsolutePath().normalize().toUri().toString());
    }

    @Bean LocaleResolver localeResolver() { return new FixedLocaleResolver(Locale.forLanguageTag("vi-VN")); }
    @Bean java.time.Clock applicationClock() { return java.time.Clock.system(java.time.ZoneId.of("Asia/Ho_Chi_Minh")); }
}
