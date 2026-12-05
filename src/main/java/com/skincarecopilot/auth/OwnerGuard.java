package com.skincarecopilot.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.lang.reflect.Type;
import java.util.Map;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

@Component
public class OwnerGuard implements HandlerInterceptor, WebMvcConfigurer {
    private final Identity identity;
    public OwnerGuard(Identity identity) { this.identity=identity; }
    @Override public void addInterceptors(InterceptorRegistry registry) { registry.addInterceptor(this).addPathPatterns("/api/**").excludePathPatterns("/api/auth/**"); }
    @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Object vars = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (vars instanceof Map<?,?> paths && paths.get("userId") instanceof String id) identity.require(id);
        String user = request.getParameter("userId"); if (user != null) identity.require(user);
        return true;
    }
    @ControllerAdvice
    public static class BodyGuard extends RequestBodyAdviceAdapter {
        private final Identity identity;
        public BodyGuard(Identity identity) { this.identity=identity; }
        @Override public boolean supports(MethodParameter method, Type target, Class<? extends HttpMessageConverter<?>> converter) {
            Class<?> owner = method.getContainingClass();
            return owner == com.skincarecopilot.chat.ChatController.class || owner == com.skincarecopilot.ingredient.IngredientController.class;
        }
        @Override public Object afterBodyRead(Object body, HttpInputMessage input, MethodParameter parameter, Type target, Class<? extends HttpMessageConverter<?>> converter) {
            if (body instanceof com.skincarecopilot.chat.ChatRequest chat && chat.userId() != null) identity.require(chat.userId());
            if (body instanceof com.skincarecopilot.ingredient.IngredientRequest ingredient && ingredient.userId() != null) identity.require(ingredient.userId());
            return body;
        }
    }
}
