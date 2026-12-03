package com.mis.taskflow.service;

import com.mis.taskflow.config.CipProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * CIP 缺口补传：默认 5 分钟扫一次，只补 MIS→OA。
 */
@Component
public class CipPendingReconcileService {

    private static final Logger log = LoggerFactory.getLogger(CipPendingReconcileService.class);

    private final CipProperties properties;
    private final CipPendingSyncService cipPendingSyncService;

    public CipPendingReconcileService(CipProperties properties, CipPendingSyncService cipPendingSyncService) {
        this.properties = properties;
        this.cipPendingSyncService = cipPendingSyncService;
    }

    @Scheduled(fixedDelayString = "${mis.cip.backfill-fixed-delay-ms:300000}")
    public void scheduledBackfill() {
        if (!properties.isReady()) {
            return;
        }
        try {
            int n = cipPendingSyncService.backfill();
            if (n > 0) {
                log.info("cip_pending_backfill queued={}", n);
            }
        } catch (Exception ex) {
            log.error("cip_pending_fail backfill", ex);
        }
    }
}
