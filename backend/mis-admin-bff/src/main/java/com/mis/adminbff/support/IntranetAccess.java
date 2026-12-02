package com.mis.adminbff.support;

import com.mis.adminbff.config.AccessProperties;
import com.mis.adminbff.config.AccessProperties.ApiAllowRule;
import com.mis.adminbff.config.AccessProperties.AppAccess;
import com.mis.adminbff.config.ImapProperties;
import com.mis.adminbff.config.SpmProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 仅内网 APP：Host 区、门户字段、API 前缀匹配。 */
@Component
public class IntranetAccess {

    public static final int FORBIDDEN_CODE = 40303;

    public static final String FORBIDDEN_JSON =
            "{\"code\":40303,\"message\":\"该应用仅允许内网访问\"}";

    private final AccessProperties accessProperties;
    private final SpmProperties spmProperties;
    private final ImapProperties imapProperties;

    public IntranetAccess(
            AccessProperties accessProperties,
            SpmProperties spmProperties,
            ImapProperties imapProperties) {
        this.accessProperties = accessProperties;
        this.spmProperties = spmProperties;
        this.imapProperties = imapProperties;
    }

    public boolean isIntranet(HttpServletRequest request) {
        return AccessHosts.isIntranet(request, accessProperties.getIntranetHosts());
    }

    public List<String> routeAllow() {
        return List.copyOf(orEmpty(accessProperties.getRouteAllow()));
    }

    public boolean isIntranetOnly(String appCode) {
        if (appCode == null || appCode.isBlank()) {
            return false;
        }
        AppAccess cfg = accessProperties.getApps().get(appCode);
        if (cfg != null) {
            return cfg.isIntranetOnly();
        }
        if ("spm".equals(appCode)) {
            return spmProperties.isIntranetOnly();
        }
        if ("imap".equals(appCode)) {
            return imapProperties.isIntranetOnly();
        }
        return false;
    }

    public List<String> routePrefixesFor(String code, String runtime, String basePath) {
        AppAccess cfg = accessProperties.getApps().get(code);
        if (cfg != null && !orEmpty(cfg.getRoutePrefixes()).isEmpty()) {
            return List.copyOf(cfg.getRoutePrefixes());
        }
        if (runtime != null && "remote".equalsIgnoreCase(runtime)) {
            return List.of("/remote/" + code);
        }
        if (runtime != null && "iframe".equalsIgnoreCase(runtime)) {
            return List.of("/iframe/" + code);
        }
        if (basePath != null && basePath.startsWith("/")) {
            return List.of(basePath.trim());
        }
        return List.of();
    }

    /**
     * 公网下应拦截的 APP code；内网或未命中前缀 / 命中 api-allow 返回 {@code null}。
     */
    public String blockedApiApp(String method, String requestUri) {
        if (method == null || requestUri == null) {
            return null;
        }
        String uri = stripContext(requestUri);
        for (Map.Entry<String, AppAccess> entry : accessProperties.getApps().entrySet()) {
            AppAccess cfg = entry.getValue();
            if (cfg == null || !cfg.isIntranetOnly()) {
                continue;
            }
            if (!matchesAnyPrefix(uri, cfg.getApiPrefixes())) {
                continue;
            }
            if (matchesAllow(method, uri, cfg.getApiAllow())) {
                return null;
            }
            return entry.getKey();
        }
        return null;
    }

    static boolean matchesAnyPrefix(String uri, List<String> prefixes) {
        for (String prefix : orEmpty(prefixes)) {
            if (matchesPrefix(uri, prefix)) {
                return true;
            }
        }
        return false;
    }

    static boolean matchesAllow(String method, String uri, List<ApiAllowRule> rules) {
        String m = method.trim().toUpperCase(Locale.ROOT);
        for (ApiAllowRule rule : orEmpty(rules)) {
            if (rule == null || rule.getPath() == null) {
                continue;
            }
            String want = rule.getMethod() == null ? "GET" : rule.getMethod().trim().toUpperCase(Locale.ROOT);
            if (!want.equals(m)) {
                continue;
            }
            if (matchesPrefix(uri, rule.getPath())) {
                return true;
            }
        }
        return false;
    }

    static boolean matchesPrefix(String uri, String prefix) {
        if (uri == null || prefix == null || prefix.isBlank()) {
            return false;
        }
        String p = prefix.trim();
        if (p.endsWith("/**")) {
            p = p.substring(0, p.length() - 3);
        }
        if (p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        return uri.equals(p) || uri.startsWith(p + "/");
    }

    private static String stripContext(String uri) {
        int q = uri.indexOf('?');
        if (q >= 0) {
            uri = uri.substring(0, q);
        }
        int sc = uri.indexOf(';');
        if (sc >= 0) {
            uri = uri.substring(0, sc);
        }
        return uri;
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
