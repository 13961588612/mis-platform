package com.mis.adminbff.support.embed.seeyon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mis.adminbff.config.EmbedIdentityProperties.TicketHostConfig;
import com.mis.adminbff.support.AgentOpsErrorCodes;
import com.mis.adminbff.support.embed.ticket.ExternalTicketIdentity;
import com.mis.common.core.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SeeyonTicketClientBabaibanTest {

    private final SeeyonTicketClient client = new SeeyonTicketClient(new ObjectMapper());

    @Test
    @DisplayName("babaiban 成功 JSON → telNumber + loginName")
    void parseSuccess() {
        String raw = """
                {"success":"true","msg":"ok","tokenId":"t1",
                 "user":{"code":"zhangsan","telNumber":"13800138000",
                         "loginName":"zhangsan","name":"张三","id":"1001"}}
                """;
        ExternalTicketIdentity id = client.parseBabaibanBody(raw, "seeyon-a8", "fp");
        assertEquals("zhangsan", id.externalUserId());
        assertEquals("13800138000", id.phone());
        assertEquals("张三", id.displayName());
        assertEquals("1001", id.memberId());
    }

    @Test
    @DisplayName("success 非 true → 40102")
    void parseRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> client.parseBabaibanBody("{\"success\":\"false\",\"msg\":\"expired\"}", "h", "fp"));
        assertEquals(AgentOpsErrorCodes.EMBED_TICKET_INVALID, ex.getCode());
    }

    @Test
    @DisplayName("无 telNumber → 40102")
    void parseNoPhone() {
        String raw = "{\"success\":\"true\",\"user\":{\"loginName\":\"a\"}}";
        BusinessException ex = assertThrows(BusinessException.class,
                () -> client.parseBabaibanBody(raw, "h", "fp"));
        assertEquals(AgentOpsErrorCodes.EMBED_TICKET_INVALID, ex.getCode());
    }

    @Test
    @DisplayName("babaiban 模式只需 base-url")
    void configuredWithoutRest() {
        TicketHostConfig c = new TicketHostConfig();
        c.setAuthMode("babaiban");
        c.setBaseUrl("http://oa.example.com");
        assertTrue(c.isBabaiban());
        assertTrue(c.isConfigured());
        c.setAuthMode("handshake");
        assertTrue(!c.isConfigured());
    }
}
