package com.mis.adminbff.dto.oa;

import com.mis.adminbff.dto.embed.TicketLoginResponse;

/**
 * OA 待办登录响应：管理台会话 + 流程实例。
 */
public record OaPendingLoginResponse(
        String accessToken,
        long expiresIn,
        TicketLoginResponse.AppInfo app,
        TicketLoginResponse.UserInfo user,
        String instanceId,
        String taskId
) {
    public static OaPendingLoginResponse of(TicketLoginResponse login, String instanceId, String taskId) {
        return new OaPendingLoginResponse(
                login.accessToken(), login.expiresIn(), login.app(), login.user(), instanceId, taskId);
    }
}
