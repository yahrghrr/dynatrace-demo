package com.demo.store;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.boot.autoconfigure.web.servlet.error.ErrorViewResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Map;

/** Sign-in check and error page for /app only. /normal and /error behave exactly as in v1. */
@Configuration
public class StoreConfig implements WebMvcConfigurer {

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addRedirectViewController("/", "/app");
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SignInCheck())
            .addPathPatterns("/app", "/app/**")
            .excludePathPatterns("/app/login", "/app/assets/**");
    }

    private static final class SignInCheck implements HandlerInterceptor {
        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                throws Exception {
            // Keeps signed-in pages out of the browser's cache after sign-out
            response.setHeader("Cache-Control", "no-store");
            HttpSession session = request.getSession(false);
            if (session != null && session.getAttribute(StoreController.USER) != null) {
                return true;
            }
            response.sendRedirect("/app/login");
            return false;
        }
    }

    /** A store page for errors under /app. Any other path keeps Spring Boot's own error page. */
    @Bean
    ErrorViewResolver storeErrorPage() {
        return (request, status, model) -> {
            String path = String.valueOf(request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI));
            return path.startsWith("/app/")
                ? new ModelAndView("failed", Map.of("status", status.value()), status)
                : null;
        };
    }
}
