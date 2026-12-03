package com.mis.adminbff.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class OaPendingServiceTest {

    @Test
    void parseWfInstanceId() {
        assertEquals("128", OaPendingService.parseWfInstanceId("{\"wfInstanceId\":128}"));
        assertNull(OaPendingService.parseWfInstanceId("{}"));
        assertNull(OaPendingService.parseWfInstanceId(null));
    }
}
