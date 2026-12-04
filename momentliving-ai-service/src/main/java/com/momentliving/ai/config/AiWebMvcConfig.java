package com.momentliving.ai.config;

import com.momentliving.security.InternalRequestVerifier;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** AI 服务端口直连兜底：所有 /ai/** 请求都必须来自带 HMAC 的网关或内部服务。 */
@Configuration
public class AiWebMvcConfig implements WebMvcConfigurer {
    private final InternalRequestVerifier verifier;

    public AiWebMvcConfig(InternalRequestVerifier verifier) {
        this.verifier = verifier;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                    throws Exception {
                if (!verifier.verify(request.getMethod(), request.getRequestURI(), request::getHeader)) {
                    response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "非法内部请求签名");
                    return false;
                }
                return true;
            }
        }).addPathPatterns("/ai/**");
    }
}
