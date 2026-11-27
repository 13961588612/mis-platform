package com.mis.adminbff.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mis.adminbff.client.model.OrgVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;
import org.springframework.boot.test.json.JacksonTester;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@JsonTest
class OrgIsStoreJacksonTest {

    @Autowired
    private ObjectMapper mapper;

    @Test
    void bffUpdateRequest_readsIsStore() throws Exception {
        String json = "{\"name\":\"n\",\"parentId\":0,\"sort\":0,\"status\":1,\"isStore\":1,\"storeCode\":\"S01\",\"storeType\":\"CSMD\"}";
        OrgUpdateRequest req = mapper.readValue(json, OrgUpdateRequest.class);
        assertEquals(1, req.isStore(), "Spring ObjectMapper must bind isStore");
    }

    @Test
    void clientOrgVo_writesIsStore() throws Exception {
        OrgVO vo = new OrgVO("1", "1", "c", "n", "0", 0, 1, null, 1, "S01", "CSMD", null, null);
        JsonNode node = mapper.readTree(mapper.writeValueAsString(vo));
        assertNotNull(node.get("isStore"), "JSON must expose isStore, got: " + node);
        assertEquals(1, node.get("isStore").asInt());
    }
}
