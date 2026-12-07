package com.mis.taskflow.service;

import com.mis.taskflow.domain.entity.BizExecutionTask;
import com.mis.taskflow.support.CipActionTypes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class ExecutionTaskLockKeyTest {

    @Test
    void cipReceiveAndUpdateUseDifferentLocks() {
        BizExecutionTask receive = task(CipActionTypes.RECEIVE, CipActionTypes.BIZ_TYPE, "1796625584886");
        BizExecutionTask update = task(CipActionTypes.UPDATE, CipActionTypes.BIZ_TYPE, "1796625584886");
        String[] r = ExecutionTaskService.lockCoordinates(receive);
        String[] u = ExecutionTaskService.lockCoordinates(update);
        assertEquals(CipActionTypes.RECEIVE, r[0]);
        assertEquals(CipActionTypes.UPDATE, u[0]);
        assertEquals("1796625584886", r[1]);
        assertEquals("1796625584886", u[1]);
        assertNotEquals(r[0], u[0]);
    }

    @Test
    void finalizeKeepsBizTypeLock() {
        BizExecutionTask t = task("FINALIZE_BIZ", "P6_BIZ", "inst-1");
        String[] k = ExecutionTaskService.lockCoordinates(t);
        assertEquals("P6_BIZ", k[0]);
        assertEquals("inst-1", k[1]);
    }

    private static BizExecutionTask task(String action, String bizType, String ref) {
        BizExecutionTask t = new BizExecutionTask();
        t.setId(1L);
        t.setActionType(action);
        t.setBizType(bizType);
        t.setBizRefId(ref);
        return t;
    }
}
