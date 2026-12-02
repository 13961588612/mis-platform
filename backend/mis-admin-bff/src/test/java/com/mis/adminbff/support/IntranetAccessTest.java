package com.mis.adminbff.support;

import com.mis.adminbff.config.AccessProperties;
import com.mis.adminbff.config.AccessProperties.ApiAllowRule;
import com.mis.adminbff.config.AccessProperties.AppAccess;
import com.mis.adminbff.config.ImapProperties;
import com.mis.adminbff.config.SpmProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IntranetAccessTest {

    private IntranetAccess access;

    @BeforeEach
    void setUp() {
        AccessProperties props = new AccessProperties();
        AppAccess system = new AppAccess();
        system.setIntranetOnly(true);
        system.setApiPrefixes(List.of("/api/v1/users", "/api/v1/menus", "/api/v1/apps"));
        ApiAllowRule apps = new ApiAllowRule();
        apps.setMethod("GET");
        apps.setPath("/api/v1/apps");
        ApiAllowRule router = new ApiAllowRule();
        router.setMethod("GET");
        router.setPath("/api/v1/menus/router");
        ApiAllowRule perms = new ApiAllowRule();
        perms.setMethod("GET");
        perms.setPath("/api/v1/menus/permissions");
        system.setApiAllow(List.of(apps, router, perms));
        props.getApps().put("system", system);

        AppAccess kb = new AppAccess();
        kb.setIntranetOnly(true);
        kb.setApiPrefixes(List.of("/api/v1/kb"));
        props.getApps().put("kb", kb);

        AppAccess spm = new AppAccess();
        spm.setIntranetOnly(true);
        spm.setApiPrefixes(List.of("/api/v1/spm"));
        props.getApps().put("spm", spm);

        access = new IntranetAccess(props, new SpmProperties(), new ImapProperties());
    }

    @Test
    void allowsPortalShellApis() {
        assertNull(access.blockedApiApp("GET", "/api/v1/apps"));
        assertNull(access.blockedApiApp("GET", "/api/v1/menus/router"));
        assertNull(access.blockedApiApp("GET", "/api/v1/menus/permissions"));
        assertNull(access.blockedApiApp("GET", "/api/v1/auth/me"));
        assertNull(access.blockedApiApp("GET", "/api/v1/ai-reports/catalog"));
    }

    @Test
    void blocksSystemAdminAndKb() {
        assertEquals("system", access.blockedApiApp("GET", "/api/v1/users"));
        assertEquals("system", access.blockedApiApp("PUT", "/api/v1/apps/1"));
        assertEquals("system", access.blockedApiApp("GET", "/api/v1/menus/tree"));
        assertEquals("kb", access.blockedApiApp("GET", "/api/v1/kb/libraries"));
        assertEquals("spm", access.blockedApiApp("GET", "/api/v1/spm/health"));
    }

    @Test
    void defaultRemoteRoutePrefix() {
        List<String> prefixes = access.routePrefixesFor("recon", "remote", "/recon");
        assertTrue(prefixes.contains("/remote/recon"));
    }
}
