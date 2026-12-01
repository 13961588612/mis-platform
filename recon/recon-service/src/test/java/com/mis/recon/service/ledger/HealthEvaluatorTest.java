package com.mis.recon.service.ledger;

import com.mis.recon.domain.config.ReconDatasource;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 健康度评估单测（G10 MVP 口径）。
 */
class HealthEvaluatorTest {

    private final HealthEvaluator evaluator = new HealthEvaluator();

    @Test
    void errorWhenMsgPresent() {
        HealthEvaluator.HealthResult r = evaluator.eval(ds(), 100, null, "boom");
        assertEquals("error", r.status);
    }

    @Test
    void emptyWhenZeroRows() {
        HealthEvaluator.HealthResult r = evaluator.eval(ds(), 0, 100, null);
        assertEquals("empty", r.status);
    }

    @Test
    void healthyWhenNoBaseline() {
        HealthEvaluator.HealthResult r = evaluator.eval(ds(), 100, null, null);
        assertEquals("healthy", r.status);
    }

    @Test
    void degradedWhenDeltaExceedsThreshold() {
        // 上次 1000，本次 200（delta 80% > 50%）
        HealthEvaluator.HealthResult r = evaluator.eval(ds(), 200, 1000, null);
        assertEquals("degraded", r.status);
    }

    @Test
    void healthyWhenDeltaWithinThreshold() {
        HealthEvaluator.HealthResult r = evaluator.eval(ds(), 600, 1000, null);
        assertEquals("healthy", r.status);
    }

    @Test
    void absFloorSuppressesSmallAbsoluteJitter() {
        // 4 → 9 行：+125% 但只差 5 行，低于绝对下限 20，不判降级
        HealthEvaluator.HealthResult r = evaluator.eval(dsWithAbsFloor(), 9, 4, null);
        assertEquals("healthy", r.status);
    }

    @Test
    void absFloorStillFlagsLargeAbsoluteChange() {
        // 4 → 60 行：差 56 行 ≥ 20，判降级
        HealthEvaluator.HealthResult r = evaluator.eval(dsWithAbsFloor(), 60, 4, null);
        assertEquals("degraded", r.status);
    }

    @Test
    void allowEmptyRangeTurnsZeroRowsHealthy() {
        // 时段取当前时间前后各 5 分钟，覆盖跨零点写法
        DateTimeFormatter hhmm = DateTimeFormatter.ofPattern("HH:mm");
        String range = LocalTime.now().minusMinutes(5).format(hhmm) + "-" + LocalTime.now().plusMinutes(5).format(hhmm);
        ReconDatasource d = new ReconDatasource();
        d.setHealthRulesJson("{\"row_count_delta_pct\":50,\"allow_empty\":\"" + range + "\"}");
        assertEquals("healthy", evaluator.eval(d, 0, 100, null).status);
    }

    @Test
    void invalidAllowEmptyFallsBackToEmpty() {
        ReconDatasource d = new ReconDatasource();
        d.setHealthRulesJson("{\"allow_empty\":\"night\"}");
        assertEquals("empty", evaluator.eval(d, 0, 100, null).status);
    }

    private ReconDatasource ds() {
        ReconDatasource ds = new ReconDatasource();
        ds.setHealthRulesJson("{\"row_count_delta_pct\":50}");
        return ds;
    }

    private ReconDatasource dsWithAbsFloor() {
        ReconDatasource ds = new ReconDatasource();
        ds.setHealthRulesJson("{\"row_count_delta_pct\":50,\"row_count_delta_abs\":20}");
        return ds;
    }
}
