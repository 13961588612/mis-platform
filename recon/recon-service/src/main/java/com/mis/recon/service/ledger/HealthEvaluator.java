package com.mis.recon.service.ledger;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mis.recon.domain.config.ReconDatasource;
import com.mis.recon.util.JsonUtil;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 健康度评估（F88，G10 MVP 口径）。
 * <ul>
 *   <li>errorMsg != null → error</li>
 *   <li>rowCount == 0 → empty；若命中 health_rules_json.allow_empty 时段（如 00:00-06:00）→ healthy</li>
 *   <li>行数波动超 row_count_delta_pct，且绝对差 ≥ row_count_delta_abs（缺省 0 = 只看百分比）→ degraded</li>
 *   <li>其余 → healthy</li>
 * </ul>
 * <p>绝对差下限用于小数据量窗口（如 5 分钟一轮、每轮个位数行）：此时百分比分母过小，
 * 4 行变 9 行即 +125%，纯百分比会把正常抖动误判为质量降级。
 * <p>null_rate_threshold / deletion_detect 等健康项 T06 扩展（登记 §13 风险 11）。
 */
@org.springframework.stereotype.Service
public class HealthEvaluator {

    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    /** 评估结果 */
    public static class HealthResult {
        public String status;
        public String detailJson;

        public HealthResult(String status, String detailJson) {
            this.status = status;
            this.detailJson = detailJson;
        }
    }

    public HealthResult eval(ReconDatasource ds, int rowCount, Integer lastSuccessRowCount, String errorMsg) {
        ObjectNode detail = JsonUtil.parseObject("{}");
        detail.put("row_count", rowCount);
        if (errorMsg != null) {
            detail.put("error_msg", errorMsg);
            return new HealthResult("error", detail.toString());
        }
        if (rowCount == 0) {
            if (allowEmptyNow(ds)) {
                detail.put("allow_empty_hit", true);
                return new HealthResult("healthy", detail.toString());
            }
            return new HealthResult("empty", detail.toString());
        }
        if (lastSuccessRowCount != null && lastSuccessRowCount > 0) {
            int absDiff = Math.abs(rowCount - lastSuccessRowCount);
            int deltaPct = absDiff * 100 / lastSuccessRowCount;
            int threshold = rowCountDeltaPct(ds);
            int absFloor = rowCountDeltaAbs(ds);
            detail.put("last_row_count", lastSuccessRowCount);
            detail.put("delta_pct", deltaPct);
            // 阈值一并落库：监控页「健康详情」要能写出「波动 62% > 阈值 50%」，否则只能显示波动值
            detail.put("threshold", threshold);
            if (absFloor > 0) {
                detail.put("abs_threshold", absFloor);
                detail.put("abs_diff", absDiff);
            }
            if (deltaPct > threshold && absDiff >= absFloor) {
                return new HealthResult("degraded", detail.toString());
            }
        }
        return new HealthResult("healthy", detail.toString());
    }

    /** health_rules_json.row_count_delta_pct；缺省 50。 */
    private int rowCountDeltaPct(ReconDatasource ds) {
        ObjectNode rules = JsonUtil.parseObject(ds.getHealthRulesJson());
        if (rules != null && rules.hasNonNull("row_count_delta_pct")) {
            return Math.max(0, rules.path("row_count_delta_pct").asInt(50));
        }
        return 50;
    }

    /**
     * health_rules_json.row_count_delta_abs（波动判降级所需的绝对行数差下限）。
     * 缺省 0 = 只看百分比（兼容未配置该字段的历史数据源）。
     */
    private int rowCountDeltaAbs(ReconDatasource ds) {
        ObjectNode rules = JsonUtil.parseObject(ds.getHealthRulesJson());
        if (rules != null && rules.hasNonNull("row_count_delta_abs")) {
            return Math.max(0, rules.path("row_count_delta_abs").asInt(0));
        }
        return 0;
    }

    /**
     * 当前时间是否落在允许空窗时段内：health_rules_json.allow_empty，格式 {@code HH:mm-HH:mm}。
     * 起 > 止 视为跨零点（如 22:00-06:00）；未配置或格式非法返回 false。
     */
    private boolean allowEmptyNow(ReconDatasource ds) {
        ObjectNode rules = JsonUtil.parseObject(ds.getHealthRulesJson());
        String raw = rules == null ? null : rules.path("allow_empty").asText(null);
        if (raw == null || raw.isBlank()) {
            return false;
        }
        String[] parts = raw.trim().split("-");
        if (parts.length != 2) {
            return false;
        }
        try {
            LocalTime start = LocalTime.parse(parts[0].trim(), HHMM);
            LocalTime end = LocalTime.parse(parts[1].trim(), HHMM);
            LocalTime now = LocalDateTime.now().toLocalTime();
            return start.isAfter(end)
                    ? !now.isBefore(start) || !now.isAfter(end)
                    : !now.isBefore(start) && !now.isAfter(end);
        } catch (DateTimeParseException e) {
            return false;
        }
    }
}
