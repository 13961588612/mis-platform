package com.mis.adminbff.service.agentops;

import com.fasterxml.jackson.databind.JsonNode;
import com.mis.adminbff.dto.agentops.SessionQuery;
import com.mis.adminbff.security.UserPermissionLoader;
import com.mis.adminbff.support.SessionScopeContext;
import com.mis.common.core.exception.BusinessException;
import com.mis.common.core.exception.ResultCode;
import com.mis.common.security.context.LoginUser;
import com.mis.common.security.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 会话「运营全量」vs「本人」数据范围闸门。
 *
 * <ul>
 *   <li>{@code agent:session:list} → 列表/详情/消息可看全部</li>
 *   <li>{@code agent:session:delete} → 可删全部</li>
 *   <li>仅 {@code agent:chat:use} / {@code ai:chat:use} → 强制本人</li>
 * </ul>
 */
@Component
public class SessionScopeGate {

    public static final String PERM_SESSION_LIST = "agent:session:list";
    public static final String PERM_SESSION_DELETE = "agent:session:delete";
    public static final String PERM_CHAT_USE = "agent:chat:use";
    public static final String PERM_AI_CHAT_USE = "ai:chat:use";

    private final UserPermissionLoader permissionLoader;

    public SessionScopeGate(UserPermissionLoader permissionLoader) {
        this.permissionLoader = permissionLoader;
    }

    public Set<String> currentPermissions() {
        LoginUser user = SecurityContextHolder.getOptional().orElse(null);
        if (user == null) {
            return Set.of();
        }
        Set<String> perms = permissionLoader.load(user);
        return perms == null ? Set.of() : perms;
    }

    public boolean canManageAllSessions() {
        return currentPermissions().contains(PERM_SESSION_LIST);
    }

    public boolean canDeleteAllSessions() {
        return currentPermissions().contains(PERM_SESSION_DELETE);
    }

    /** 当前登录用户主键字符串；未登录返回 null。 */
    public String currentUserId() {
        return SecurityContextHolder.getOptional()
                .map(LoginUser::getUserId)
                .map(String::valueOf)
                .orElse(null);
    }

    /**
     * 无运营列表权时强制 {@code user_id=当前用户}，忽略客户端伪造。
     */
    public SessionQuery enforceListQuery(SessionQuery query) {
        if (canManageAllSessions()) {
            return query;
        }
        String self = requireCurrentUserId();
        SessionQuery base = query == null
                ? new SessionQuery(null, null, self, null, null, null, null, null, null, null)
                : query;
        return new SessionQuery(
                base.agentId(),
                base.channel(),
                self,
                base.keyword(),
                base.from(),
                base.to(),
                base.includeEmpty(),
                base.includeWorkerSessions(),
                base.page(),
                base.pageSize());
    }

    /**
     * 在会话下游调用外包一层 scope 头；{@code all} 或 {@code self}。
     */
    public <T> T withScope(boolean allSessions, Supplier<T> action) {
        SessionScopeContext.set(allSessions ? SessionScopeContext.SCOPE_ALL : SessionScopeContext.SCOPE_SELF);
        try {
            return action.get();
        } finally {
            SessionScopeContext.clear();
        }
    }

    /**
     * 无运营列表权时校验会话归属；非本人按不存在处理（防枚举）。
     */
    public void assertReadable(JsonNode session) {
        if (canManageAllSessions()) {
            return;
        }
        if (!ownedByCurrentUser(session)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "会话不存在");
        }
    }

    public boolean ownedByCurrentUser(JsonNode session) {
        if (session == null || session.isNull() || session.isMissingNode()) {
            return false;
        }
        String self = currentUserId();
        if (!StringUtils.hasText(self)) {
            return false;
        }
        Set<String> keys = identityKeys();
        String owner = text(session, "user_id");
        if (StringUtils.hasText(owner) && keys.contains(owner.trim())) {
            return true;
        }
        String mis = text(session, "mis_user_id");
        return StringUtils.hasText(mis) && keys.contains(mis.trim());
    }

    /**
     * 批量删除：有删全部权则原样；否则只保留本人会话 id（非本人静默丢掉，与下游幂等一致）。
     */
    public List<String> filterDeletableIds(List<String> ids, java.util.function.Function<String, JsonNode> loadSession) {
        if (canDeleteAllSessions()) {
            return ids;
        }
        List<String> kept = new ArrayList<>();
        for (String id : ids) {
            if (!StringUtils.hasText(id)) {
                continue;
            }
            JsonNode session = loadSession.apply(id.trim());
            if (ownedByCurrentUser(session)) {
                kept.add(id.trim());
            }
        }
        return kept;
    }

    public void assertDeletable(JsonNode session) {
        if (canDeleteAllSessions()) {
            return;
        }
        if (!ownedByCurrentUser(session)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "会话不存在");
        }
    }

    private String requireCurrentUserId() {
        String self = currentUserId();
        if (!StringUtils.hasText(self)) {
            throw new BusinessException(ResultCode.UNAUTHORIZED);
        }
        return self;
    }

    private Set<String> identityKeys() {
        Set<String> keys = new LinkedHashSet<>();
        SecurityContextHolder.getOptional().ifPresent(user -> {
            if (user.getUserId() != null) {
                keys.add(String.valueOf(user.getUserId()));
            }
            if (user.getEmployeeId() != null) {
                keys.add(String.valueOf(user.getEmployeeId()));
            }
            if (StringUtils.hasText(user.getUsername())) {
                keys.add(user.getUsername().trim());
            }
        });
        return keys;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull() || !v.isValueNode()) {
            return null;
        }
        String s = v.asText(null);
        return StringUtils.hasText(s) ? s : null;
    }
}
