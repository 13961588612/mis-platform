package com.mis.adminbff.support;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Collection;
import java.util.Locale;

/**
 * 从请求取出浏览器入口 Host（去端口），供仅内网判定。
 *
 * <p>优先 {@code X-Forwarded-Host}：nginx 写 {@code $host} 后，网关会改写 {@code Host}
 * 为下游（localhost / BFF IP）。不要用 {@code X-Forwarded-For}（最左可伪造）。
 */
public final class AccessHosts {

    public static final String FORWARDED_HOST = "X-Forwarded-Host";

    private AccessHosts() {
    }

    public static String clientHost(HttpServletRequest request) {
        if (request == null) {
            return "";
        }
        String forwarded = request.getHeader(FORWARDED_HOST);
        if (forwarded != null && !forwarded.isBlank()) {
            return normalize(forwarded.split(",")[0].trim());
        }
        return normalize(request.getHeader("Host"));
    }

    public static boolean isIntranet(HttpServletRequest request, Collection<String> intranetHosts) {
        return isIntranet(clientHost(request), intranetHosts);
    }

    public static boolean isIntranet(String host, Collection<String> intranetHosts) {
        if (host == null || host.isBlank() || intranetHosts == null || intranetHosts.isEmpty()) {
            return false;
        }
        String normalized = normalize(host);
        for (String allowed : intranetHosts) {
            if (normalized.equals(normalize(allowed))) {
                return true;
            }
        }
        return false;
    }

    /** 小写、去 scheme/path、去端口；IPv6 {@code [::1]:port} → {@code ::1}。 */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String host = raw.trim().toLowerCase(Locale.ROOT);
        int scheme = host.indexOf("://");
        if (scheme >= 0) {
            host = host.substring(scheme + 3);
        }
        int slash = host.indexOf('/');
        if (slash >= 0) {
            host = host.substring(0, slash);
        }
        if (host.startsWith("[")) {
            int close = host.indexOf(']');
            if (close > 0) {
                return host.substring(1, close);
            }
        }
        long colonCount = host.chars().filter(c -> c == ':').count();
        if (colonCount == 1) {
            host = host.substring(0, host.indexOf(':'));
        }
        return host;
    }
}
