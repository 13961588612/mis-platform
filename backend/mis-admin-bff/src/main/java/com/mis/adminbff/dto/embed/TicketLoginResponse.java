package com.mis.adminbff.dto.embed;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * 管理台 ticket 登录响应（与 mis-auth {@code LoginResponse} JSON 对齐）。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TicketLoginResponse(
        String accessToken,
        long expiresIn,
        AppInfo app,
        UserInfo user
) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AppInfo(String id, String code, String name) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record UserInfo(
            String id,
            String employeeId,
            String username,
            String realName,
            String avatarUrl,
            String deptId,
            String deptName,
            List<String> roles,
            boolean mustChangePassword
    ) {
    }
}
