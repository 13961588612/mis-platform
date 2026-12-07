package com.mis.taskflow.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mis.common.core.exception.BusinessException;
import com.mis.taskflow.client.IamPhoneClient;
import com.mis.taskflow.config.CipProperties;
import com.mis.taskflow.domain.entity.SysTask;
import com.mis.taskflow.domain.repository.BizExecutionTaskRepository;
import com.mis.taskflow.domain.repository.SysTaskRepository;
import com.mis.taskflow.domain.repository.WfInstanceRepository;
import com.mis.taskflow.support.CipActionTypes;
import com.mis.taskflow.support.TaskflowStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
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
    void enabledWithoutRegisterCodeDoesNotEnqueue() {
        properties.setEnabled(true);
        properties.setOaBaseUrl("http://oa.example");
        properties.setMisWeb("http://mis.example");
        properties.setRestUsername("rest");
        properties.setRestPassword("secret");
        org.junit.jupiter.api.Assertions.assertEquals("register_code_blank", properties.notReadyReason());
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

    @Test
    void retransmitOpenWithPhoneEnqueuesReceive() {
        readyCip();
        SysTask task = openTask();
        when(taskRepository.findById(99L)).thenReturn(Optional.of(task));
        when(iamPhoneClient.findPhone(7L)).thenReturn("13800000000");

        service.retransmit(1L, 99L);

        verify(executionTaskService).enqueue(
                eq(1L), nullable(Long.class), eq(CipActionTypes.RECEIVE), eq(CipActionTypes.BIZ_TYPE), eq("99"), any());
    }

    @Test
    void retransmitLocalClosedRejected() {
        readyCip();
        SysTask task = openTask();
        task.setStatus(TaskflowStatus.Task.APPROVED);
        when(taskRepository.findById(99L)).thenReturn(Optional.of(task));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.retransmit(1L, 99L));
        assertTrue(ex.getMessage().contains("本地已处理"));
        verify(executionTaskService, never()).enqueue(anyLong(), any(), any(), any(), any(), any());
    }

    @Test
    void enqueueReceiveSkipsWhenLocalClosed() {
        readyCip();
        SysTask task = openTask();
        task.setStatus(TaskflowStatus.Task.REJECTED);
        when(taskRepository.findById(99L)).thenReturn(Optional.of(task));

        service.enqueueReceive(1L, 99L, null, true);

        verify(executionTaskService, never()).enqueue(anyLong(), any(), any(), any(), any(), any());
    }

    @Test
    void receiveOmitsH5urlWhenH5WebBlank() {
        readyCip();
        when(taskRepository.findById(99L)).thenReturn(Optional.of(openTask()));
        when(iamPhoneClient.findPhone(7L)).thenReturn("13800000000");

        service.enqueueReceive(1L, 99L, null, true);

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(executionTaskService).enqueue(
                eq(1L), nullable(Long.class), eq(CipActionTypes.RECEIVE), eq(CipActionTypes.BIZ_TYPE), eq("99"),
                payload.capture());
        assertTrue(payload.getValue().contains("\"url\":\"http://mis.example/oa/pending?taskId=99\""));
        assertFalse(payload.getValue().contains("h5url"));
    }

    @Test
    void receiveIncludesH5urlWhenH5WebSet() {
        readyCip();
        properties.setH5Web("http://h5.example/");
        when(taskRepository.findById(99L)).thenReturn(Optional.of(openTask()));
        when(iamPhoneClient.findPhone(7L)).thenReturn("13800000000");

        service.enqueueReceive(1L, 99L, null, true);

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(executionTaskService).enqueue(
                eq(1L), nullable(Long.class), eq(CipActionTypes.RECEIVE), eq(CipActionTypes.BIZ_TYPE), eq("99"),
                payload.capture());
        assertTrue(payload.getValue().contains("\"h5url\":\"http://h5.example/oa/pending?taskId=99\""));
    }

    private void readyCip() {
        properties.setEnabled(true);
        properties.setRegisterCode("mis");
        properties.setOaBaseUrl("http://oa.example");
        properties.setMisWeb("http://mis.example");
        properties.setRestUsername("rest");
        properties.setRestPassword("secret");
    }

    private static SysTask openTask() {
        SysTask task = new SysTask();
        task.setId(99L);
        task.setTenantId(1L);
        task.setTaskType("APPROVE");
        task.setStatus(TaskflowStatus.Task.PENDING);
        task.setAssigneeId(7L);
        task.setBizTitle("请假");
        task.setBizType("FORM");
        task.setBizRefId("1");
        return task;
    }
}
