package com.mis.adminbff.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 仅内网 APP 政策（{@code mis.access}）。Host 白名单 + 每 APP 路由/API 前缀。
 *
 * <p>权威：[intranet-only-apps-plan.md](docs/architecture/intranet-only-apps-plan.md)。
 */
@ConfigurationProperties(prefix = "mis.access")
public class AccessProperties {

    /** 去端口后的 Host；命中则为内网。 */
    private List<String> intranetHosts = new ArrayList<>(List.of(
            "10.254.26.34", "localhost", "127.0.0.1", "::1"));

    /** 全局前端路由放行（不属于任何仅内网 APP）。 */
    private List<String> routeAllow = new ArrayList<>(List.of("/login", "/portal", "/task", "/embed", "/sso", "/oa"));

    private Map<String, AppAccess> apps = new LinkedHashMap<>();

    public List<String> getIntranetHosts() {
        return intranetHosts;
    }

    public void setIntranetHosts(List<String> intranetHosts) {
        this.intranetHosts = intranetHosts != null ? intranetHosts : new ArrayList<>();
    }

    public List<String> getRouteAllow() {
        return routeAllow;
    }

    public void setRouteAllow(List<String> routeAllow) {
        this.routeAllow = routeAllow != null ? routeAllow : new ArrayList<>();
    }

    public Map<String, AppAccess> getApps() {
        return apps;
    }

    public void setApps(Map<String, AppAccess> apps) {
        this.apps = apps != null ? apps : new LinkedHashMap<>();
    }

    public static class AppAccess {

        private boolean intranetOnly;

        private List<String> routePrefixes = new ArrayList<>();

        private List<String> apiPrefixes = new ArrayList<>();

        private List<ApiAllowRule> apiAllow = new ArrayList<>();

        public boolean isIntranetOnly() {
            return intranetOnly;
        }

        public void setIntranetOnly(boolean intranetOnly) {
            this.intranetOnly = intranetOnly;
        }

        public List<String> getRoutePrefixes() {
            return routePrefixes;
        }

        public void setRoutePrefixes(List<String> routePrefixes) {
            this.routePrefixes = routePrefixes != null ? routePrefixes : new ArrayList<>();
        }

        public List<String> getApiPrefixes() {
            return apiPrefixes;
        }

        public void setApiPrefixes(List<String> apiPrefixes) {
            this.apiPrefixes = apiPrefixes != null ? apiPrefixes : new ArrayList<>();
        }

        public List<ApiAllowRule> getApiAllow() {
            return apiAllow;
        }

        public void setApiAllow(List<ApiAllowRule> apiAllow) {
            this.apiAllow = apiAllow != null ? apiAllow : new ArrayList<>();
        }
    }

    public static class ApiAllowRule {

        private String method = "GET";

        private String path = "";

        public String getMethod() {
            return method;
        }

        public void setMethod(String method) {
            this.method = method;
        }

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }
    }
}
