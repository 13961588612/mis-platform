package com.mis.recon.service.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 行过滤（数据源 fetch_config_json.row_filter）：命中 = 排除出对账数据集。
 */
class RowFilterTest {

    private final ObjectMapper om = new ObjectMapper();

    private JsonNode json(String s) throws Exception {
        return om.readTree(s);
    }

    @Test
    void notNullExcludesCancelledFlow() throws Exception {
        List<RowFilter> f = RowFilter.parse(json("""
                [{"field":"cancel_time","op":"not_null"}]
                """));
        assertEquals(1, f.size());
        // 有取消时间 → 命中（排除）
        assertTrue(RowFilter.hit(f, json("{\"code\":\"A\",\"cancel_time\":\"2026-11-19 10:00:00\"}")));
        // 无取消时间 / null / 空串 / 字段不存在 → 不命中（保留）
        assertFalse(RowFilter.hit(f, json("{\"code\":\"A\",\"cancel_time\":null}")));
        assertFalse(RowFilter.hit(f, json("{\"code\":\"A\",\"cancel_time\":\"   \"}")));
        assertFalse(RowFilter.hit(f, json("{\"code\":\"A\"}")));
    }

    @Test
    void equalsAndNotEquals() throws Exception {
        List<RowFilter> eq = RowFilter.parse(json("[{\"field\":\"status\",\"op\":\"eq\",\"value\":\"FAIL\"}]"));
        assertTrue(RowFilter.hit(eq, json("{\"status\":\"FAIL\"}")));
        assertFalse(RowFilter.hit(eq, json("{\"status\":\"OK\"}")));
        assertFalse(RowFilter.hit(eq, json("{\"status\":null}")));

        List<RowFilter> ne = RowFilter.parse(json("[{\"field\":\"status\",\"op\":\"ne\",\"value\":\"OK\"}]"));
        assertTrue(RowFilter.hit(ne, json("{\"status\":\"FAIL\"}")));
        assertFalse(RowFilter.hit(ne, json("{\"status\":\"OK\"}")));
    }

    @Test
    void emptyOrUnknownConfigNeverFilters() throws Exception {
        assertFalse(RowFilter.hit(RowFilter.parse(null), json("{\"a\":1}")));
        assertFalse(RowFilter.hit(RowFilter.parse(json("[]")), json("{\"a\":1}")));
        // 缺字段 / 缺操作符 → 该条被忽略
        assertEquals(0, RowFilter.parse(json("[{\"op\":\"not_null\"},{\"field\":\"a\"}]")).size());
        // 未知操作符 → 不生效（宁可不滤，也不误杀）
        List<RowFilter> unknown = RowFilter.parse(json("[{\"field\":\"a\",\"op\":\"gt\",\"value\":\"1\"}]"));
        assertFalse(RowFilter.hit(unknown, json("{\"a\":\"9\"}")));
    }

    @Test
    void fieldNameCaseInsensitive() throws Exception {
        // Oracle 返回大写列名（record_data 键为大写），配置里按小写别名写 → 仍须命中
        List<RowFilter> f = RowFilter.parse(json("""
                [{"field":"cxsj","op":"not_null"}]
                """));
        assertTrue(RowFilter.hit(f, json("{\"JLBH\":\"41499684\",\"CXSJ\":\"2026-11-18 19:11:01\"}")));
        assertFalse(RowFilter.hit(f, json("{\"JLBH\":\"41499684\",\"CXSJ\":null}")));
        // 反向：配置大写、键小写
        List<RowFilter> upper = RowFilter.parse(json("[{\"field\":\"CXSJ\",\"op\":\"not_null\"}]"));
        assertTrue(RowFilter.hit(upper, json("{\"cxsj\":\"2026-11-18 19:11:01\"}")));
        // eq 也走同一取值逻辑
        List<RowFilter> eq = RowFilter.parse(json("[{\"field\":\"status\",\"op\":\"eq\",\"value\":\"VOID\"}]"));
        assertTrue(RowFilter.hit(eq, json("{\"STATUS\":\"VOID\"}")));
    }

    @Test
    void anyConditionHitExcludes() throws Exception {
        List<RowFilter> f = RowFilter.parse(json("""
                [{"field":"cancel_time","op":"not_null"},{"field":"status","op":"eq","value":"VOID"}]
                """));
        assertTrue(RowFilter.hit(f, json("{\"status\":\"VOID\"}")));
        assertTrue(RowFilter.hit(f, json("{\"cancel_time\":\"2026-11-19 10:00:00\"}")));
        assertFalse(RowFilter.hit(f, json("{\"status\":\"OK\"}")));
    }
}
