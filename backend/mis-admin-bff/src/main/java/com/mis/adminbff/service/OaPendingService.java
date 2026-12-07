package com.mis.adminbff.service;

import com.mis.adminbff.client.AuthWebClient;
import com.mis.adminbff.client.TaskflowWebClient;
import com.mis.adminbff.client.model.TaskVO;
import com.mis.adminbff.dto.embed.EmbedTicketExchangeRequest;
import com.mis.adminbff.dto.embed.TicketLoginCall;
import com.mis.adminbff.dto.oa.OaPendingLoginRequest;
import com.mis.adminbff.dto.oa.OaPendingLoginResponse;
import com.mis.common.core.exception.BusinessException;
import com.mis.common.core.exception.ResultCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * CIP 待办打开页：handshake 验 v5ticket → 管理台会话 → 解析 wfInstanceId。
 */
@Service
public class OaPendingService {

    private static final Logger log = LoggerFactory.getLogger(OaPendingService.class);

    private final EmbedIdentityService embedIdentityService;
    private final TaskflowWebClient taskflowWebClient;

    public OaPendingService(EmbedIdentityService embedIdentityService, TaskflowWebClient taskflowWebClient) {
        this.embedIdentityService = embedIdentityService;
        this.taskflowWebClient = taskflowWebClient;
    }

    public PendingOutcome login(OaPendingLoginRequest request, TicketLoginCall call) {
        String hostId = StringUtils.hasText(request.hostId()) ? request.hostId().trim() : "seeyon-a8";
        EmbedTicketExchangeRequest ticketReq = new EmbedTicketExchangeRequest(hostId, request.ticket());
        EmbedIdentityService.PendingLoginResult mapped =
                embedIdentityService.loginByPendingTicket(ticketReq, call);
        String instanceId = null;
        try {
            Long id = Long.valueOf(request.taskId().trim());
            log.info("oa pending-login load-task: taskId={}, tenantId={}", id, mapped.tenantId());
            TaskVO task = taskflowWebClient.getTask(id, mapped.tenantId());
            instanceId = parseWfInstanceId(task == null ? null : task.metadata());
            log.info("oa pending-login load-task ok: taskId={}, hasTask={}, instanceId={}",
                    id, task != null, instanceId);
        } catch (BusinessException ex) {
            log.warn("oa pending-login load-task fail: taskId={}, code={}, msg={}",
                    request.taskId(), ex.getCode(), ex.getMessage());
            throw ex;
        } catch (Exception ex) {
            log.warn("oa pending-login load-task unexpected: taskId={}, type={}, msg={}",
                    request.taskId(), ex.getClass().getSimpleName(), ex.getMessage());
        }
        if (!StringUtils.hasText(instanceId)) {
            log.warn("oa pending-login no-instance: taskId={}", request.taskId());
            throw new BusinessException(ResultCode.NOT_FOUND, "待办不存在或未关联流程");
        }
        OaPendingLoginResponse body = OaPendingLoginResponse.of(
                mapped.session().login(), instanceId, request.taskId().trim());
        return new PendingOutcome(mapped.session(), body);
    }

    public record PendingOutcome(AuthWebClient.IssuedSession session, OaPendingLoginResponse body) {
    }

    static String parseWfInstanceId(String metadata) {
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
            return metadata.substring(start, end);
        } catch (Exception ex) {
            return null;
        }
    }
}
