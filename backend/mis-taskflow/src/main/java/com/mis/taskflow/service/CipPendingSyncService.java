package com.mis.taskflow.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mis.common.core.exception.BusinessException;
import com.mis.common.core.exception.ResultCode;
import com.mis.taskflow.client.IamPhoneClient;
import com.mis.taskflow.config.CipProperties;
import com.mis.taskflow.domain.entity.SysTask;
import com.mis.taskflow.domain.entity.WfInstance;
import com.mis.taskflow.domain.repository.BizExecutionTaskRepository;
import com.mis.taskflow.domain.repository.SysTaskRepository;
import com.mis.taskflow.domain.repository.WfInstanceRepository;
import com.mis.taskflow.dto.CipGapVO;
import com.mis.taskflow.support.CipActionTypes;
import com.mis.taskflow.support.TaskflowStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CIP 待办入队：receive / updatePendingState。缺手机号、开关关闭均跳过，不阻断审批。
 */
@Service
public class CipPendingSyncService {

    private static final Logger log = LoggerFactory.getLogger(CipPendingSyncService.class);
    private static final DateTimeFormatter CIP_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final List<String> IN_FLIGHT = List.of(
            TaskflowStatus.Execution.WAITING, TaskflowStatus.Execution.SUCCESS);

    private final CipProperties properties;
    private final IamPhoneClient iamPhoneClient;
    private final ExecutionTaskService executionTaskService;
    private final SysTaskRepository taskRepository;
    private final WfInstanceRepository instanceRepository;
    private final BizExecutionTaskRepository executionTaskRepository;
    private final ObjectMapper objectMapper;

    public CipPendingSyncService(
            CipProperties properties,
            IamPhoneClient iamPhoneClient,
            ExecutionTaskService executionTaskService,
            SysTaskRepository taskRepository,
            WfInstanceRepository instanceRepository,
            BizExecutionTaskRepository executionTaskRepository,
            ObjectMapper objectMapper) {
        this.properties = properties;
        this.iamPhoneClient = iamPhoneClient;
        this.executionTaskService = executionTaskService;
        this.taskRepository = taskRepository;
        this.instanceRepository = instanceRepository;
        this.executionTaskRepository = executionTaskRepository;
        this.objectMapper = objectMapper;
    }

    public void enqueueReceive(Long tenantId, Long sysTaskId, WfInstance instance) {
        enqueueReceive(tenantId, sysTaskId, instance, false);
    }

    public void enqueueReceive(Long tenantId, Long sysTaskId, WfInstance instance, boolean force) {
        if (!properties.isReady() || sysTaskId == null) {
            return;
        }
        SysTask task = taskRepository.findById(sysTaskId).orElse(null);
        if (task == null || !tenantId.equals(task.getTenantId()) || SysTask.TYPE_CC.equals(task.getTaskType())) {
            return;
        }
        if (!force && hasInFlight(CipActionTypes.RECEIVE, sysTaskId)) {
            return;
        }
        String phone = iamPhoneClient.findPhone(task.getAssigneeId());
        if (!StringUtils.hasText(phone)) {
            log.info("cip_pending_skip_no_phone taskId={} assigneeId={}", sysTaskId, task.getAssigneeId());
            return;
        }
        Map<String, Object> payload = receivePayload(task, instance, phone);
        enqueue(tenantId, instance, CipActionTypes.RECEIVE, sysTaskId, payload);
        log.info("cip_pending_receive queued taskId={}", sysTaskId);
    }

    public void enqueueUpdate(Long tenantId, Long sysTaskId, WfInstance instance, String state, String subState) {
        enqueueUpdate(tenantId, sysTaskId, instance, state, subState, false);
    }

    public void enqueueUpdate(
            Long tenantId, Long sysTaskId, WfInstance instance,
            String state, String subState, boolean force) {
        if (!properties.isReady() || sysTaskId == null) {
            return;
        }
        SysTask task = taskRepository.findById(sysTaskId).orElse(null);
        if (task == null || !tenantId.equals(task.getTenantId()) || SysTask.TYPE_CC.equals(task.getTaskType())) {
            return;
        }
        if (!force && hasInFlight(CipActionTypes.UPDATE, sysTaskId)) {
            return;
        }
        Map<String, Object> payload = updatePayload(task, state, subState);
        enqueue(tenantId, instance, CipActionTypes.UPDATE, sysTaskId, payload);
        log.info("cip_pending_update queued taskId={} state={} subState={}", sysTaskId, state, subState);
    }

    /** 按当前 MIS 状态再发（单边重传）。不改审批结论。 */
    public void retransmit(Long tenantId, Long sysTaskId) {
        if (!properties.isReady()) {
            throw new BusinessException(ResultCode.VALIDATION_ERROR, "CIP 未启用或配置不完整");
        }
        SysTask task = taskRepository.findById(sysTaskId)
                .orElseThrow(() -> new BusinessException(ResultCode.NOT_FOUND, "待办不存在"));
        if (!tenantId.equals(task.getTenantId())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权操作该待办");
        }
        if (SysTask.TYPE_CC.equals(task.getTaskType())) {
            throw new BusinessException(ResultCode.VALIDATION_ERROR, "抄送不推 CIP");
        }
        WfInstance instance = loadInstance(task);
        if (isOpen(task.getStatus())) {
            enqueueReceive(tenantId, sysTaskId, instance, true);
            return;
        }
        if (!hasSuccess(CipActionTypes.RECEIVE, sysTaskId)) {
            enqueueReceive(tenantId, sysTaskId, instance, true);
        }
        String[] st = updateStateOf(task.getStatus());
        enqueueUpdate(tenantId, sysTaskId, instance, st[0], st[1], true);
    }

    /** 只补缺口：已 SUCCESS / 在途 WAITING 不覆盖。 */
    public int backfill() {
        if (!properties.isReady()) {
            return 0;
        }
        LocalDateTime before = LocalDateTime.now().minusSeconds(properties.getBackfillGraceSeconds());
        int limit = properties.getBackfillBatchSize();
        int n = 0;
        var pageable = PageRequest.of(0, limit);
        List<SysTask> pending = taskRepository
                .findByDeletedAndTaskTypeNotAndStatusInAndCreatedAtLessThanEqualOrderByCreatedAtAsc(
                        0, SysTask.TYPE_CC,
                        List.of(TaskflowStatus.Task.PENDING, TaskflowStatus.Task.APPROVING),
                        before, pageable);
        for (SysTask task : pending) {
            if (hasInFlight(CipActionTypes.RECEIVE, task.getId())) {
                continue;
            }
            enqueueReceive(task.getTenantId(), task.getId(), loadInstance(task), false);
            n++;
        }
        List<SysTask> closed = taskRepository
                .findByDeletedAndTaskTypeNotAndStatusInAndCreatedAtLessThanEqualOrderByCreatedAtAsc(
                        0, SysTask.TYPE_CC,
                        List.of(TaskflowStatus.Task.APPROVED, TaskflowStatus.Task.REJECTED,
                                TaskflowStatus.Task.CANCELLED),
                        before, pageable);
        for (SysTask task : closed) {
            if (hasInFlight(CipActionTypes.UPDATE, task.getId())) {
                continue;
            }
            String[] st = updateStateOf(task.getStatus());
            enqueueUpdate(task.getTenantId(), task.getId(), loadInstance(task), st[0], st[1], false);
            n++;
        }
        return n;
    }

    public List<CipGapVO> listGaps(int limit) {
        if (!properties.isEnabled()) {
            return List.of();
        }
        int cap = Math.min(Math.max(limit, 1), 200);
        LocalDateTime before = LocalDateTime.now().minusSeconds(properties.getBackfillGraceSeconds());
        var pageable = PageRequest.of(0, cap);
        List<CipGapVO> gaps = new ArrayList<>();
        List<SysTask> pending = taskRepository
                .findByDeletedAndTaskTypeNotAndStatusInAndCreatedAtLessThanEqualOrderByCreatedAtAsc(
                        0, SysTask.TYPE_CC,
                        List.of(TaskflowStatus.Task.PENDING, TaskflowStatus.Task.APPROVING),
                        before, pageable);
        for (SysTask task : pending) {
            if (hasSuccess(CipActionTypes.RECEIVE, task.getId())) {
                continue;
            }
            String phone = iamPhoneClient.findPhone(task.getAssigneeId());
            String kind = StringUtils.hasText(phone) ? "RECEIVE_MISSING" : "NO_PHONE";
            gaps.add(toGap(kind, task));
        }
        List<SysTask> closed = taskRepository
                .findByDeletedAndTaskTypeNotAndStatusInAndCreatedAtLessThanEqualOrderByCreatedAtAsc(
                        0, SysTask.TYPE_CC,
                        List.of(TaskflowStatus.Task.APPROVED, TaskflowStatus.Task.REJECTED,
                                TaskflowStatus.Task.CANCELLED),
                        before, pageable);
        for (SysTask task : closed) {
            if (hasSuccess(CipActionTypes.UPDATE, task.getId())) {
                continue;
            }
            gaps.add(toGap("UPDATE_MISSING", task));
        }
        return gaps.size() > cap ? gaps.subList(0, cap) : gaps;
    }

    private void enqueue(
            Long tenantId, WfInstance instance, String actionType, Long sysTaskId, Map<String, Object> payload) {
        Long instanceId = instance == null ? null : instance.getId();
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception ex) {
            throw new IllegalStateException("CIP payload 序列化失败");
        }
        executionTaskService.enqueue(
                tenantId, instanceId, actionType, CipActionTypes.BIZ_TYPE, String.valueOf(sysTaskId), json);
    }

    private Map<String, Object> receivePayload(SysTask task, WfInstance instance, String phone) {
        String title = instance != null && StringUtils.hasText(instance.getTitle())
                ? instance.getTitle().trim() : task.getBizTitle();
        String sender = instance != null ? instance.getInitiatorName() : null;
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("registerCode", properties.getRegisterCode());
        map.put("taskId", String.valueOf(task.getId()));
        map.put("title", title);
        map.put("senderName", sender == null ? "" : sender);
        map.put("thirdReceiverId", String.valueOf(task.getAssigneeId()));
        map.put("noneBindingReceiver", phone);
        map.put("creationDate", task.getCreatedAt() == null ? CIP_TIME.format(LocalDateTime.now())
                : CIP_TIME.format(task.getCreatedAt()));
        map.put("state", "0");
        map.put("url", pendingUrl(task.getId()));
        return map;
    }

    private Map<String, Object> updatePayload(SysTask task, String state, String subState) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("registerCode", properties.getRegisterCode());
        map.put("taskId", String.valueOf(task.getId()));
        map.put("state", state);
        if (subState != null) {
            map.put("subState", subState);
        }
        return map;
    }

    private String pendingUrl(Long sysTaskId) {
        String base = properties.getMisWeb();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/oa/pending?taskId=" + sysTaskId;
    }

    private boolean hasInFlight(String actionType, Long sysTaskId) {
        return executionTaskRepository.existsByBizTypeAndActionTypeAndBizRefIdAndTxStatusIn(
                CipActionTypes.BIZ_TYPE, actionType, String.valueOf(sysTaskId), IN_FLIGHT);
    }

    private boolean hasSuccess(String actionType, Long sysTaskId) {
        return executionTaskRepository.existsByBizTypeAndActionTypeAndBizRefIdAndTxStatusIn(
                CipActionTypes.BIZ_TYPE, actionType, String.valueOf(sysTaskId),
                List.of(TaskflowStatus.Execution.SUCCESS));
    }

    private WfInstance loadInstance(SysTask task) {
        Long instId = parseWfInstanceId(task.getMetadata());
        if (instId == null) {
            return null;
        }
        return instanceRepository.findById(instId).orElse(null);
    }

    static Long parseWfInstanceId(String metadata) {
        if (!StringUtils.hasText(metadata) || "{}".equals(metadata.trim())) {
            return null;
        }
        try {
            String key = "\"wfInstanceId\"";
            int i = metadata.indexOf(key);
            if (i < 0) {
                return null;
            }
            int colon = metadata.indexOf(':', i + key.length());
            if (colon < 0) {
                return null;
            }
            int end = colon + 1;
            while (end < metadata.length() && Character.isWhitespace(metadata.charAt(end))) {
                end++;
            }
            int start = end;
            while (end < metadata.length() && Character.isDigit(metadata.charAt(end))) {
                end++;
            }
            if (start == end) {
                return null;
            }
            return Long.parseLong(metadata.substring(start, end));
        } catch (Exception ex) {
            return null;
        }
    }

    private static String[] updateStateOf(String status) {
        if (TaskflowStatus.Task.APPROVED.equals(status)) {
            return new String[] {"1", "0"};
        }
        if (TaskflowStatus.Task.REJECTED.equals(status)) {
            return new String[] {"1", "3"};
        }
        return new String[] {"2", null};
    }

    private static boolean isOpen(String status) {
        return TaskflowStatus.Task.PENDING.equals(status) || TaskflowStatus.Task.APPROVING.equals(status);
    }

    private static CipGapVO toGap(String kind, SysTask task) {
        return new CipGapVO(kind, String.valueOf(task.getId()), task.getStatus(),
                task.getBizTitle(), String.valueOf(task.getAssigneeId()));
    }
}
