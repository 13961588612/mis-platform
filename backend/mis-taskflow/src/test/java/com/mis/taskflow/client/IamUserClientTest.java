package com.mis.taskflow.client;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.http.HttpMethod.POST;

class IamUserClientTest {

    @Test
    void prefersRealNameOverUsername() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://iam.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        IamUserClient client = new IamUserClient(builder, "http://iam.test");

        server.expect(requestTo("http://iam.test/internal/v1/users/briefs"))
                .andExpect(method(POST))
                .andExpect(content().json("{\"tenantId\":1,\"ids\":[42]}"))
                .andRespond(withSuccess("""
                        {"code":0,"message":"ok","data":[{"id":42,"username":"zhang","realName":"张三"}]}
                        """, MediaType.APPLICATION_JSON));

        Map<Long, String> names = client.findDisplayNames(1L, List.of(42L));
        assertEquals("张三", names.get(42L));
        server.verify();
    }

    @Test
    void fallsBackToUsernameWhenRealNameBlank() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://iam.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        IamUserClient client = new IamUserClient(builder, "http://iam.test");

        server.expect(requestTo("http://iam.test/internal/v1/users/briefs"))
                .andExpect(method(POST))
                .andRespond(withSuccess("""
                        {"code":0,"message":"ok","data":[{"id":7,"username":"admin","realName":null}]}
                        """, MediaType.APPLICATION_JSON));

        assertEquals("admin", client.findDisplayName(1L, 7L));
        server.verify();
    }

    @Test
    void returnsEmptyOnFailure() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://iam.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        IamUserClient client = new IamUserClient(builder, "http://iam.test");

        server.expect(requestTo("http://iam.test/internal/v1/users/briefs"))
                .andExpect(method(POST))
                .andRespond(withSuccess("""
                        {"code":50000,"message":"down","data":null}
                        """, MediaType.APPLICATION_JSON));

        assertTrue(client.findDisplayNames(1L, List.of(1L)).isEmpty());
        server.verify();
    }
}
