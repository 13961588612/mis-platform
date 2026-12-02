package com.mis.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 内部按已映射用户签发管理台会话（无密码）。仅 {@code /internal/v1/auth}。
 */
public record SessionByUserRequest(
        @NotNull(message = "userId 不能为空")
        Long userId,
        @NotBlank(message = "appCode 不能为空")
        String appCode,
        String source
) {
}
