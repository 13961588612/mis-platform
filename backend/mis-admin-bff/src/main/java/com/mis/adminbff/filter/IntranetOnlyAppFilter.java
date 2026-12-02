package com.mis.adminbff.filter;

import com.mis.adminbff.support.IntranetAccess;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 公网调用仅内网 APP 的 API 前缀时返回 40303。内网 Host 整单放行。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 40)
public class IntranetOnlyAppFilter extends OncePerRequestFilter {

    private final IntranetAccess intranetAccess;

    public IntranetOnlyAppFilter(IntranetAccess intranetAccess) {
        this.intranetAccess = intranetAccess;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri != null && uri.startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (intranetAccess.isIntranet(request)) {
            filterChain.doFilter(request, response);
            return;
        }
        String blocked = intranetAccess.blockedApiApp(request.getMethod(), request.getRequestURI());
        if (blocked == null) {
            filterChain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(IntranetAccess.FORBIDDEN_JSON);
    }
}
