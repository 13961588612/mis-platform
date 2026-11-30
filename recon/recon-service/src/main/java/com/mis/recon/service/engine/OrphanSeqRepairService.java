package com.mis.recon.service.engine;

import com.mis.recon.dao.LedgerDao;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 孤儿行补偿巡检（F96 补充）：捞回"序号被消费游标越过、再也不会进数据集"的台账行。
 * <p>背景：台账 update_seq 必须严格单调；一旦某行写得更晚却拿到更小的号（历史上的序列 CACHE=100、
 * 连接池各会话持有号段），消费口径 {@code update_seq > 游标 AND <= 水位} 就会永久跳过它，
 * 于是"两边都有数据却报单边差异"且无法自愈。</p>
 * <p>由 {@code ConfirmJob} 定时调用；重打号幂等（同一行最多一次进入下一个消费窗口），
 * 单次限量，异常时逐轮消化。</p>
 */
@Slf4j
@Service
public class OrphanSeqRepairService {

    private final LedgerDao ledgerDao;

    /** 扫描窗口（分钟）：倒挂只发生在紧邻的相邻批次，短窗口即够，同时避开历史数据里被人为重打号过的行 */
    @Value("${recon.orphan-repair.window-minutes:60}")
    private int windowMinutes;

    /** 单次重打号上限 */
    @Value("${recon.orphan-repair.max-rows:200}")
    private int maxRows;

    public OrphanSeqRepairService(LedgerDao ledgerDao) {
        this.ledgerDao = ledgerDao;
    }

    /** 巡检并补偿；返回重打号行数。 */
    public int repair() {
        int repaired = ledgerDao.repairInvertedSeq(windowMinutes, maxRows);
        if (repaired > 0) {
            log.warn("orphan seq repair: restamped {} rows (windowMinutes={}, maxRows={})",
                    repaired, windowMinutes, maxRows);
        }
        return repaired;
    }
}
