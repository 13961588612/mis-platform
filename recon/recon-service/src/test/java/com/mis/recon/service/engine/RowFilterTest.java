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

    /* ---------------- 检查级筛选（保留语义，方向与数据源级相反） ---------------- */

    @Test
    void checkLevelKeepSemantics() throws Exception {
        // 未配置 → 全部保留
        assertTrue(RowFilter.keep(RowFilter.parse(null), json("{\"handle_type\":41}")));
        assertTrue(RowFilter.keep(RowFilter.parse(json("[]")), json("{\"handle_type\":41}")));
        // 配 handle_type=39：命中保留，未命中不保留（数字/字符串均可）
        List<RowFilter> f = RowFilter.parse(json("[{\"field\":\"handle_type\",\"op\":\"eq\",\"value\":\"39\"}]"));
        assertTrue(RowFilter.keep(f, json("{\"handle_type\":\"39\"}")));
        assertTrue(RowFilter.keep(f, json("{\"handle_type\":39}")));
        assertFalse(RowFilter.keep(f, json("{\"handle_type\":\"41\"}")));
        // 同一条件：hit（排除语义）与 keep（保留语义）方向相反
        assertTrue(RowFilter.hit(f, json("{\"handle_type\":\"39\"}")));
    }

    @Test
    void visibilityCombinesIncludeAndExclude() throws Exception {
        List<RowFilter> include = RowFilter.parse(json("[{\"field\":\"handle_type\",\"op\":\"eq\",\"value\":\"39\"}]"));
        List<RowFilter> exclude = RowFilter.parse(json("[{\"field\":\"is_cancel\",\"op\":\"eq\",\"value\":\"1\"}]"));
        // 命中检查级 + 未命中数据源级 → 可见
        assertTrue(RowFilter.visible(include, exclude, json("{\"handle_type\":\"39\",\"is_cancel\":\"0\"}")));
        // 检查级未命中 → 不可见
        assertFalse(RowFilter.visible(include, exclude, json("{\"handle_type\":\"41\",\"is_cancel\":\"0\"}")));
        // 数据源级命中（已取消）→ 不可见
        assertFalse(RowFilter.visible(include, exclude, json("{\"handle_type\":\"39\",\"is_cancel\":\"1\"}")));
        // 两层都不配置 → 可见
        assertTrue(RowFilter.visible(null, null, json("{\"any\":1}")));
    }
}
