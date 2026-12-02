package com.mis.recon.service.engine;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 行过滤条件（数据源 fetch_config_json.row_filter）。
 * <p>语义：<b>命中 = 该行排除出对账数据集</b>（台账不变，审计完整）。多条之间 AND——任一条命中即排除。</p>
 * <p>典型用法：取消/作废的流水（如 cancel_time 有值）本身不该参与对账，配置
 * {@code [{"field":"cancel_time","op":"not_null"}]} 即可把它挡在数据集外，
 * 同时配合 {@link PoolService} 的"锚点失效即关闭差异"避免历史差异永久挂着。</p>
 */
public record RowFilter(String field, String op, String value) {

    /** JSON 数组 → 过滤条件；字段/操作符缺失的条目静默跳过 */
    public static List<RowFilter> parse(JsonNode arr) {
        List<RowFilter> list = new ArrayList<>();
        if (arr == null || !arr.isArray()) {
            return list;
        }
        for (JsonNode n : arr) {
            String field = n.path("field").asText(null);
            String op = n.path("op").asText(null);
            if (field == null || field.isBlank() || op == null || op.isBlank()) {
                continue;
            }
            list.add(new RowFilter(field.trim(), op.trim(), n.path("value").asText(null)));
        }
        return list;
    }

    /** 任一条件命中即返回 true（该行应被排除） */
    public static boolean hit(List<RowFilter> filters, JsonNode recordData) {
        if (filters == null || filters.isEmpty()) {
            return false;
        }
        for (RowFilter f : filters) {
            if (f.matches(recordData)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 检查级过滤（保留语义）：未配置=全部保留；配置后任一条件命中才保留。
     * <p>与数据源级 {@link #hit}（排除语义）方向相反：一个"命中即要"，一个"命中即不要"。</p>
     */
    public static boolean keep(List<RowFilter> include, JsonNode recordData) {
        return include == null || include.isEmpty() || hit(include, recordData);
    }

    /** 行对某检查是否可见：先过检查级保留，再过数据源级排除 */
    public static boolean visible(List<RowFilter> include, List<RowFilter> exclude, JsonNode recordData) {
        return keep(include, recordData) && !hit(exclude, recordData);
    }

    public boolean matches(JsonNode recordData) {
        if (recordData == null || !recordData.isObject()) {
            return false;
        }
        JsonNode v = fieldNode(recordData);
        boolean blank = v == null || v.isNull() || (v.isValueNode() && v.asText().isBlank());
        return switch (op) {
            case "not_null" -> !blank;
            case "is_null" -> blank;
            case "eq" -> !blank && value != null && value.equals(v.asText());
            case "ne" -> !blank && value != null && !value.equals(v.asText());
            default -> false;   // 未知操作符：不生效（宁可不过滤，也不误杀）
        };
    }

    /**
     * 取字段值：先精确匹配，再忽略大小写匹配。
     * <p>record_data 的键按源库返回列名原样存储（Oracle 常为大写），而配置里常按 SQL 别名写小写，
     * 精确匹配会静默不命中——这里统一按不区分大小写兜底。</p>
     */
    private JsonNode fieldNode(JsonNode recordData) {
        JsonNode v = recordData.get(field);
        if (v != null) {
            return v;
        }
        Iterator<Map.Entry<String, JsonNode>> it = recordData.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            if (e.getKey().equalsIgnoreCase(field)) {
                return e.getValue();
            }
        }
        return null;
    }
}
