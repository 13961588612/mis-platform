package com.mis.adminbff.dto.oa;

import jakarta.validation.constraints.NotBlank;

/**
 * OA CIP 待办穿透登录：{@code POST /api/v1/oa/pending/login}。
 */
public record OaPendingLoginRequest(
        @NotBlank(message = "taskId 不能为空")
        String taskId,
        @NotBlank(message = "ticket 不能为空")
        String ticket,
        String hostId
) {
}
