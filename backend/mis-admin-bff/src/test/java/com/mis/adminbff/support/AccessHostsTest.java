package com.mis.adminbff.support;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccessHostsTest {

    private static final List<String> HOSTS = List.of("10.254.26.34", "localhost", "127.0.0.1", "::1");

    @Test
    void stripsPortAndScheme() {
        assertEquals("10.254.26.34", AccessHosts.normalize("10.254.26.34:80"));
        assertEquals("localhost", AccessHosts.normalize("localhost:5174"));
        assertEquals("::1", AccessHosts.normalize("[::1]:5174"));
        assertEquals("ssl.springland.com.cn", AccessHosts.normalize("SSL.Springland.com.cn"));
    }

    @Test
    void prefersForwardedHostOverHost() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Host", "localhost:8081");
        req.addHeader("X-Forwarded-Host", "ssl.springland.com.cn");
        assertEquals("ssl.springland.com.cn", AccessHosts.clientHost(req));
        assertFalse(AccessHosts.isIntranet(req, HOSTS));
    }

    @Test
    void intranetWhenForwardedHostIsS2() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Host", "127.0.0.1:8081");
        req.addHeader("X-Forwarded-Host", "10.254.26.34");
        assertTrue(AccessHosts.isIntranet(req, HOSTS));
    }

    @Test
    void forgedXffDoesNotElevate() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Host", "ssl.springland.com.cn");
        req.addHeader("X-Forwarded-Host", "ssl.springland.com.cn");
        req.addHeader("X-Forwarded-For", "10.1.1.1, 8.8.8.8");
        assertFalse(AccessHosts.isIntranet(req, HOSTS));
    }

    @Test
    void localViteUsesHostWhenNoForwarded() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Host", "localhost:5174");
        assertTrue(AccessHosts.isIntranet(req, HOSTS));
    }
}
