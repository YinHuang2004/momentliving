package com.momentliving.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/** 优惠券配置写接口的服务内授权兜底；订单与支付接口不在此路径范围内。 */
@Component
public class AdminVoucherWriteInterceptor implements HandlerInterceptor {
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (HttpMethod.GET.matches(request.getMethod())) {
            return true;
        }
        String adminId = request.getHeader("X-Admin-Id");
        if (adminId != null && !adminId.isBlank()) {
            return true;
        }
        response.sendError(HttpServletResponse.SC_FORBIDDEN, "仅平台管理员可执行优惠券管理操作");
        return false;
    }
}
