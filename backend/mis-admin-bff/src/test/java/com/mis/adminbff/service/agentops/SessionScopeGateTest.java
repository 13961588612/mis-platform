package com.mis.adminbff.service.agentops;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mis.adminbff.dto.agentops.SessionQuery;
import com.mis.adminbff.security.UserPermissionLoader;
import com.mis.common.security.context.LoginUser;
import com.mis.common.security.context.SecurityContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SessionScopeGateTest {

    @Mock
    private UserPermissionLoader permissionLoader;

    private SessionScopeGate gate;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        gate = new SessionScopeGate(permissionLoader);
        LoginUser user = new LoginUser();
        user.setUserId(1795681069933L);
        user.setTenantId(1L);
        user.setAppId(1L);
        user.setUsername("chengjingbo");
        SecurityContextHolder.setLoginUser(user);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clear();
    }

    @Test
    @DisplayName("无 session:list 时列表强制 user_id=当前用户，覆盖客户端伪造")
    void enforceListQueryPinsSelfWithoutSessionList() {
        when(permissionLoader.load(any())).thenReturn(Set.of("agent:chat:use"));
        SessionQuery forged = new SessionQuery(
                "mis-copilot", null, "someone-else", null, null, null, null, null, 1, 50);
        SessionQuery scoped = gate.enforceListQuery(forged);
        assertEquals("1795681069933", scoped.userId());
        assertEquals("mis-copilot", scoped.agentId());
        assertFalse(gate.canManageAllSessions());
    }

    @Test
    @DisplayName("有 session:list 时不改写 user_id")
    void enforceListQueryPassthroughWithSessionList() {
        when(permissionLoader.load(any())).thenReturn(Set.of("agent:session:list"));
        SessionQuery q = new SessionQuery(
                null, null, "other-user", null, null, null, null, null, 1, 20);
        SessionQuery scoped = gate.enforceListQuery(q);
        assertEquals("other-user", scoped.userId());
        assertTrue(gate.canManageAllSessions());
    }

    @Test
    @DisplayName("本人会话 ownedByCurrentUser 为 true")
    void ownedByCurrentUserMatchesUserId() {
        ObjectNode session = mapper.createObjectNode();
        session.put("user_id", "1795681069933");
        assertTrue(gate.ownedByCurrentUser(session));
    }
}
