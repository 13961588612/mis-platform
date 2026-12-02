package com.mis.recon.service.engine;

import com.mis.recon.dao.DetailDao;
import com.mis.recon.dao.LedgerDao;
import com.mis.recon.domain.ledger.ReconSourceRecord;
import com.mis.recon.domain.runtime.LedgerRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 未平差异池（F93，T05-spec §8 / §10.2）：池扫描 + 经锚表还原台账当前值。
 * <p>池范围 = pending/confirmed 且 unhandled 且账龄内；time_window 检查不参与（§18.3，调用方控制）。</p>
 */
@Service
public class PoolService {

    private static final Logger log = LoggerFactory.getLogger(PoolService.class);

    private final DetailDao detailDao;
    private final LedgerDao ledgerDao;

    public PoolService(DetailDao detailDao, LedgerDao ledgerDao) {
        this.detailDao = detailDao;
        this.ledgerDao = ledgerDao;
    }

    public List<LedgerRow> openAndRestore(String scenarioCode, String checkName, int poolMaxAgeDays) {
        return openAndRestore(scenarioCode, checkName, poolMaxAgeDays, Map.of(), Map.of());
    }

    /** 兼容重载：仅数据源级排除条件 */
    public List<LedgerRow> openAndRestore(String scenarioCode, String checkName, int poolMaxAgeDays,
                                          Map<String, List<RowFilter>> excludeByDs) {
        return openAndRestore(scenarioCode, checkName, poolMaxAgeDays, Map.of(), excludeByDs);
    }

    /**
     * 池扫描 + 还原：返回还原的台账行（source=pool，poolDetailId 回指差异）。
     * <p>锚行对应的台账已逻辑删除 → 视为该侧为空（不还原，留待判定流转）。</p>
     * <p>某条差异的<b>全部锚点都失效</b>（台账已无该行 / 逻辑删除 / 检查级筛选未命中 / 命中数据源行过滤）
     * → 证据不再成立，就地关闭该差异（resolved + resolved_reason），不再放回数据集；否则它会被每轮还原、永远配不上。</p>
     *
     * @param includeByDs ds_code → 检查级保留条件（未命中即视为该侧证据不可见）
     * @param excludeByDs ds_code → 数据源级排除条件
     */
    public List<LedgerRow> openAndRestore(String scenarioCode, String checkName, int poolMaxAgeDays,
                                          Map<String, List<RowFilter>> includeByDs,
                                          Map<String, List<RowFilter>> excludeByDs) {
        return openAndRestore(scenarioCode, checkName, poolMaxAgeDays, includeByDs, excludeByDs, Set.of());
    }

    /**
     * 同上，并忽略指定数据源的单边差异：某差异的<b>全部锚点</b>都落在忽略集合内时，
     * 说明它只剩被忽略的一侧，就地关闭（resolved_reason=unmatched_ignored），不再还原。
     */
    public List<LedgerRow> openAndRestore(String scenarioCode, String checkName, int poolMaxAgeDays,
                                          Map<String, List<RowFilter>> includeByDs,
                                          Map<String, List<RowFilter>> excludeByDs,
                                          Set<String> ignoreUnmatchedDs) {
        List<DetailDao.PoolRow> pool = detailDao.openPool(scenarioCode, checkName, poolMaxAgeDays);
        if (pool.isEmpty()) {
            return List.of();
        }
        // 按 ds 聚合 record_key，批量还原
        Map<String, List<String>> keysByDs = new HashMap<>();
        for (DetailDao.PoolRow p : pool) {
            keysByDs.computeIfAbsent(p.dsCode, k -> new ArrayList<>()).add(p.recordKey);
        }
        Map<String, ReconSourceRecord> found = new HashMap<>();
        keysByDs.forEach((ds, keys) -> {
            for (ReconSourceRecord rec : ledgerDao.queryByKeys(ds, keys)) {
                found.put(ds + ":" + rec.getRecordKey(), rec);
            }
        });

        Map<Long, List<DetailDao.PoolRow>> anchorsByDetail = new LinkedHashMap<>();
        for (DetailDao.PoolRow p : pool) {
            anchorsByDetail.computeIfAbsent(p.detailId, k -> new ArrayList<>()).add(p);
        }

        List<LedgerRow> rows = new ArrayList<>(pool.size());
        int closed = 0;
        for (Map.Entry<Long, List<DetailDao.PoolRow>> e : anchorsByDetail.entrySet()) {
            if (ignoreUnmatchedDs != null && !ignoreUnmatchedDs.isEmpty() && allIgnored(e.getValue(), ignoreUnmatchedDs)) {
                detailDao.markResolved(e.getKey(), "unmatched_ignored");
                closed++;
                continue;
            }
            List<LedgerRow> restored = new ArrayList<>(e.getValue().size());
            boolean excludedByFilter = false;
            for (DetailDao.PoolRow p : e.getValue()) {
                ReconSourceRecord rec = found.get(p.dsCode + ":" + p.recordKey);
                if (rec == null || rec.getIsDeleted() != null && rec.getIsDeleted() != 0) {
                    continue;
                }
                LedgerRow row = LedgerRow.of(rec, "pool").toBuilder()
                        .poolDetailId(p.detailId)
                        .build();
                if (!RowFilter.visible(includeByDs == null ? null : includeByDs.get(p.dsCode),
                        excludeByDs == null ? null : excludeByDs.get(p.dsCode), row.getRecordData())) {
                    excludedByFilter = true;
                    continue;
                }
                restored.add(row);
            }
            if (restored.isEmpty()) {
                detailDao.markResolved(e.getKey(), excludedByFilter ? "anchor_excluded" : "anchor_missing");
                closed++;
            } else {
                rows.addAll(restored);
            }
        }
        if (closed > 0) {
            log.info("recon pool close: scenario={} check={} closed={} (anchor_excluded|anchor_missing)",
                    scenarioCode, checkName, closed);
        }
        return rows;
    }

    /** 该差异的全部锚点是否都落在忽略集合内 */
    private static boolean allIgnored(List<DetailDao.PoolRow> anchors, Set<String> ignoreDs) {
        for (DetailDao.PoolRow p : anchors) {
            if (!ignoreDs.contains(p.dsCode)) {
                return false;
            }
        }
        return true;
    }
}
