package com.mis.adminbff.support.embed.seeyon;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mis.adminbff.config.EmbedIdentityProperties.TicketHostConfig;
import com.mis.adminbff.support.AgentOpsErrorCodes;
import com.mis.adminbff.support.embed.seeyon.SeeyonTicketClient.HandshakeResult;
import com.mis.adminbff.support.embed.seeyon.SeeyonTicketClient.MemberPhone;
import com.mis.adminbff.support.embed.ticket.ExternalTicketIdentity;
import com.mis.common.core.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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

    @Test
    @DisplayName("握手正文与头 LoginName 不同时用正文当登录名")
    void handshakePrefersBodyLogin() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("LoginName", "100012");
        headers.add("MemberId", "-123456");
        headers.add("MemberName", "张三");
        HandshakeResult parsed = client.parseHandshakeIdentity(headers, "zhangsan");
        assertEquals("zhangsan", parsed.loginName());
        assertEquals("body", parsed.loginSource());
        assertEquals("100012", parsed.headerLogin());
        assertEquals("-123456", parsed.memberId());
    }

    @Test
    @DisplayName("无正文时仍用头 LoginName")
    void handshakeFallsBackToHeader() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("LoginName", "100012");
        HandshakeResult parsed = client.parseHandshakeIdentity(headers, "<html>ok</html>");
        assertEquals("100012", parsed.loginName());
        assertEquals("header", parsed.loginSource());
    }

    @Test
    @DisplayName("orgMember data 包装与 properties.telnumber")
    void parseOrgMemberNestedPhone() throws Exception {
        MemberPhone member = client.parseOrgMemberBody(
                "{\"data\":{\"id\":\"1\",\"name\":\"张三\",\"properties\":{\"telnumber\":\"13800138000\"}}}");
        assertEquals("13800138000", member.telNumber());
        assertEquals("张三", member.name());
    }

    @Test
    @DisplayName("orgMember 空对象无手机号")
    void parseOrgMemberEmpty() throws Exception {
        MemberPhone member = client.parseOrgMemberBody("{}");
        assertNull(member.telNumber());
        assertNull(member.name());
    }
}
