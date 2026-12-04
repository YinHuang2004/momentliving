package com.momentliving.config;

import com.momentliving.security.InternalRequestVerifier;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 文件服务直连兜底：文件读写必须来自带 HMAC 的网关或内部 Feign。 */
@Configuration
public class FileWebMvcConfig implements WebMvcConfigurer {
    private final InternalRequestVerifier verifier;

    public FileWebMvcConfig(InternalRequestVerifier verifier) {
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
        }).addPathPatterns("/file/**");
    }
}
