package com.momentliving.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/** 店铺管理写接口的服务内授权兜底，防止绕过网关直连。 */
@Component
public class AdminWriteInterceptor implements HandlerInterceptor {
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String path = request.getRequestURI();
        if (HttpMethod.GET.matches(request.getMethod()) || path.startsWith("/shop/favorite/")) {
            return true;
        }
        if (hasText(request.getHeader("X-Admin-Id"))) {
            return true;
        }
        response.sendError(HttpServletResponse.SC_FORBIDDEN, "仅平台管理员可执行店铺管理操作");
        return false;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
