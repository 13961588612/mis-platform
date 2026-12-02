package com.mis.auth.support;

import com.mis.auth.config.AuthProperties;
import com.mis.auth.dto.LoginClientInfo;
import com.mis.auth.service.RefreshTokenService;
import com.mis.common.security.jwt.JwtProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Refresh Cookie 与登录客户端信息（login / refresh / 内部签发会话共用）。
 */
@Component
public class AuthCookieSupport {

    private final RefreshTokenService refreshTokenService;
    private final AuthProperties authProperties;
    private final JwtProperties jwtProperties;

    public AuthCookieSupport(
            RefreshTokenService refreshTokenService,
            AuthProperties authProperties,
            JwtProperties jwtProperties) {
        this.refreshTokenService = refreshTokenService;
        this.authProperties = authProperties;
        this.jwtProperties = jwtProperties;
    }

    public ResponseCookie refreshCookie(String appCode, String refreshToken, HttpServletRequest httpRequest) {
        AuthProperties.Cookie cookieProps = authProperties.getCookie();
        long refreshTtlSeconds = jwtProperties.getRefreshTokenTtlSeconds();
        if (refreshTtlSeconds <= 0) {
            refreshTtlSeconds = 604800L;
        }
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie.from(
                        refreshTokenService.cookieName(appCode), refreshToken)
                .httpOnly(true)
                .path(resolveCookiePath(httpRequest))
                .maxAge(Duration.ofSeconds(refreshTtlSeconds));
        applySameSite(builder, cookieProps.getSameSite());
        if (cookieProps.isSecure()) {
            builder.secure(true);
        }
        return builder.build();
    }

    public ResponseCookie clearCookie(String name, HttpServletRequest httpRequest) {
        AuthProperties.Cookie cookieProps = authProperties.getCookie();
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie.from(name, "")
                .httpOnly(true)
                .path(resolveCookiePath(httpRequest))
                .maxAge(0);
        applySameSite(builder, cookieProps.getSameSite());
        if (cookieProps.isSecure()) {
            builder.secure(true);
        }
        return builder.build();
    }

    /**
     * Cookie Path：优先边缘 {@code X-Forwarded-Prefix}
     * （外网 {@code /ai-askdata-client}、OA 跳板 {@code /display-helper-client}），
     * 否则用配置 {@code mis.auth.cookie.path}（内网 {@code /mis}）。
     */
    public String resolveCookiePath(HttpServletRequest httpRequest) {
        String forwarded = httpRequest.getHeader("X-Forwarded-Prefix");
        String normalized = normalizePublicPrefix(forwarded);
        if (normalized != null) {
            return normalized;
        }
        String configured = authProperties.getCookie().getPath();
        return (configured == null || configured.isBlank()) ? "/" : configured.trim();
    }

    /** 仅允许已约定的公共前缀，防止任意 Path 注入。 */
    public static String normalizePublicPrefix(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        int comma = value.indexOf(',');
        if (comma > 0) {
            value = value.substring(0, comma).trim();
        }
        if (value.endsWith("/") && value.length() > 1) {
            value = value.substring(0, value.length() - 1);
        }
        return switch (value) {
            case "/mis", "/ai-askdata-client", "/display-helper-client" -> value;
            default -> null;
        };
    }

    public static LoginClientInfo clientInfo(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip != null && !ip.isBlank()) {
            int comma = ip.indexOf(',');
            ip = comma > 0 ? ip.substring(0, comma).trim() : ip.trim();
        } else {
            ip = request.getRemoteAddr();
        }
        return new LoginClientInfo(ip, request.getHeader("User-Agent"));
    }

    private static void applySameSite(ResponseCookie.ResponseCookieBuilder builder, String sameSite) {
        if (sameSite != null && !sameSite.isBlank()) {
            builder.sameSite(sameSite.trim());
        }
    }
}
