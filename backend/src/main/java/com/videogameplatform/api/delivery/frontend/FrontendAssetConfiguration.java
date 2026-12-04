package com.videogameplatform.api.delivery.frontend;

import java.time.Duration;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Cache policy for the packaged frontend's static files (#656).
 *
 * <p>Vite writes every file it fingerprints under {@code /assets/build/}, so a changed file always
 * has a new URL and browsers may keep it for a year without asking again. The remaining {@code
 * /assets/} files come from {@code frontend/public} with stable names, so they get a short policy
 * instead. Without these handlers Spring Security's default {@code no-store} applies to them.
 */
@Configuration(proxyBeanMethods = false)
class FrontendAssetConfiguration implements WebMvcConfigurer {

    static final CacheControl FINGERPRINTED =
            CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable();
    static final CacheControl STABLE_NAME = CacheControl.maxAge(Duration.ofDays(1)).cachePublic();

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/assets/build/**")
                .addResourceLocations("classpath:/static/assets/build/")
                .setCacheControl(FINGERPRINTED);
        registry.addResourceHandler("/assets/**")
                .addResourceLocations("classpath:/static/assets/")
                .setCacheControl(STABLE_NAME);
    }
}
