package com.mis.org.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 回归：record 组件名 {@code isStore} 的访问器为 {@code isStore()}，
 * Jackson 可能按 boolean is-getter 规则序列化成 {@code store}，导致前后端读写丢失。
 */
class OrgIsStoreJacksonTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void orgVo_serializesIsStoreKey() throws Exception {
        OrgVO vo = new OrgVO(
                "1", "1", "c", "n", "0", 0, 1, null, 1, "S01", "CSMD", null, null);
        JsonNode node = mapper.readTree(mapper.writeValueAsString(vo));
        assertNotNull(node.get("isStore"), "JSON must use isStore, got: " + node);
        assertEquals(1, node.get("isStore").asInt());
    }

    @Test
    void orgUpdate_deserializesIsStoreFromClient() throws Exception {
        String json = "{\"name\":\"n\",\"isStore\":1,\"storeCode\":\"S01\",\"storeType\":\"CSMD\"}";
        OrgUpdateRequest req = mapper.readValue(json, OrgUpdateRequest.class);
        assertEquals(1, req.isStore());
        assertEquals("S01", req.storeCode());
        assertEquals("CSMD", req.storeType());
    }
}
