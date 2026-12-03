package com.mis.taskflow.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mis.taskflow.client.IamPhoneClient;
import com.mis.taskflow.config.CipProperties;
import com.mis.taskflow.domain.repository.BizExecutionTaskRepository;
import com.mis.taskflow.domain.repository.SysTaskRepository;
import com.mis.taskflow.domain.repository.WfInstanceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CipPendingSyncServiceTest {

    @Mock private IamPhoneClient iamPhoneClient;
    @Mock private ExecutionTaskService executionTaskService;
    @Mock private SysTaskRepository taskRepository;
    @Mock private WfInstanceRepository instanceRepository;
    @Mock private BizExecutionTaskRepository executionTaskRepository;

    private CipProperties properties;
    private CipPendingSyncService service;

    @BeforeEach
    void setUp() {
        properties = new CipProperties();
        service = new CipPendingSyncService(
                properties, iamPhoneClient, executionTaskService,
                taskRepository, instanceRepository, executionTaskRepository, new ObjectMapper());
    }

    @Test
    void disabledDoesNotEnqueue() {
        properties.setEnabled(false);
        service.enqueueReceive(1L, 99L, null);
        verify(executionTaskService, never()).enqueue(anyLong(), any(), any(), any(), any(), any());
        verify(taskRepository, never()).findById(anyLong());
    }

    @Test
    void parseWfInstanceId() {
        org.junit.jupiter.api.Assertions.assertEquals(
                128L, CipPendingSyncService.parseWfInstanceId("{\"wfInstanceId\":128,\"wfNode\":\"approve\"}"));
        org.junit.jupiter.api.Assertions.assertNull(CipPendingSyncService.parseWfInstanceId("{}"));
    }
}
