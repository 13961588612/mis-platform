package com.mis.adminbff.service.agentops;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mis.adminbff.client.AgentOpsClient;
import com.mis.adminbff.dto.agentops.SessionQuery;
import com.mis.adminbff.security.UserPermissionLoader;
import com.mis.adminbff.service.KbSubjectProxyService;
import com.mis.common.security.context.LoginUser;
import com.mis.common.security.context.SecurityContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentOpsFacadeSessionScopeTest {

    @Mock
    private AgentOpsClient client;
    @Mock
    private SkillPermissionCodeService skillPermissionCodeService;
    @Mock
    private AgentOpsGrantService agentOpsGrantService;
    @Mock
    private SkillCategoryService skillCategoryService;
    @Mock
    private KbSubjectProxyService subjectProxyService;
    @Mock
    private UserPermissionLoader permissionLoader;

    private AgentOpsFacadeService facade;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        SessionScopeGate gate = new SessionScopeGate(permissionLoader);
        facade = new AgentOpsFacadeService(
                client,
                skillPermissionCodeService,
                agentOpsGrantService,
                skillCategoryService,
                subjectProxyService,
                mapper,
                gate);
        LoginUser user = new LoginUser();
        user.setUserId(100L);
        user.setTenantId(1L);
        user.setAppId(1L);
        SecurityContextHolder.setLoginUser(user);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clear();
    }

    @Test
    @DisplayName("listSessions：仅 chat:use 时下游 user_id 钉死为当前用户")
    void listSessionsForcesSelfUserId() {
        when(permissionLoader.load(any())).thenReturn(Set.of("agent:chat:use"));
        when(client.listSessions(anyMap())).thenReturn(mapper.createObjectNode());

        facade.listSessions(new SessionQuery(
                "mis-copilot", null, "999", null, null, null, null, null, 1, 50));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(client).listSessions(captor.capture());
        assertEquals("100", captor.getValue().get("user_id"));
        assertEquals("mis-copilot", captor.getValue().get("agent_id"));
    }

    @Test
    @DisplayName("listSessions：有 session:list 时保留客户端 user_id")
    void listSessionsKeepsUserIdForOps() {
        when(permissionLoader.load(any())).thenReturn(Set.of("agent:session:list"));
        when(client.listSessions(anyMap())).thenReturn(mapper.createObjectNode());

        facade.listSessions(new SessionQuery(
                null, null, "1795681069933", null, null, null, null, null, 1, 50));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(client).listSessions(captor.capture());
        assertEquals("1795681069933", captor.getValue().get("user_id"));
    }

    @Test
    @DisplayName("getSession：本人可读")
    void getSessionAllowsOwner() {
        when(permissionLoader.load(any())).thenReturn(Set.of("agent:chat:use"));
        ObjectNode session = mapper.createObjectNode();
        session.put("session_id", "s1");
        session.put("user_id", "100");
        when(client.getSession("s1")).thenReturn(session);

        assertEquals("s1", facade.getSession("s1").path("session_id").asText());
    }
}
