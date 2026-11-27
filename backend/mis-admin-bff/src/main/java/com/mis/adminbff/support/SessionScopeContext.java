package com.mis.adminbff.support;

/**
 * 请求级会话数据范围：透传给 ai-platform（{@code X-Mis-Session-Scope}）。
 *
 * <p>{@code all} = 运营可看/删全部；{@code self} = 仅本人。由
 * {@code AgentOpsFacadeService} 按权限写入，{@code AgentOpsTransport} 读出后下发。
 */
public final class SessionScopeContext {

    public static final String SCOPE_ALL = "all";
    public static final String SCOPE_SELF = "self";
    public static final String HEADER_SESSION_SCOPE = "X-Mis-Session-Scope";

    private static final ThreadLocal<String> SCOPE = new ThreadLocal<>();

    private SessionScopeContext() {
    }

    public static void set(String scope) {
        if (scope == null || scope.isBlank()) {
            SCOPE.remove();
        } else {
            SCOPE.set(scope.trim());
        }
    }

    public static String get() {
        return SCOPE.get();
    }

    public static void clear() {
        SCOPE.remove();
    }
}
