package com.mis.recon.service.engine;

import com.mis.recon.dao.LedgerDao;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 孤儿行补偿巡检单测：配置项（扫描窗口/单次上限）透传到 DAO，返回值如实上报。
 */
class OrphanSeqRepairServiceTest {

    @Test
    void repairPassesConfiguredWindowAndLimit() {
        LedgerDao ledgerDao = Mockito.mock(LedgerDao.class);
        when(ledgerDao.repairInvertedSeq(60, 200)).thenReturn(3);
        OrphanSeqRepairService service = new OrphanSeqRepairService(ledgerDao);
        ReflectionTestUtils.setField(service, "windowMinutes", 60);
        ReflectionTestUtils.setField(service, "maxRows", 200);

        assertEquals(3, service.repair());
        verify(ledgerDao).repairInvertedSeq(60, 200);
    }

    @Test
    void repairReturnsZeroWhenNothingInverted() {
        LedgerDao ledgerDao = Mockito.mock(LedgerDao.class);
        when(ledgerDao.repairInvertedSeq(60, 200)).thenReturn(0);
        OrphanSeqRepairService service = new OrphanSeqRepairService(ledgerDao);
        ReflectionTestUtils.setField(service, "windowMinutes", 60);
        ReflectionTestUtils.setField(service, "maxRows", 200);

        assertEquals(0, service.repair());
    }
}
