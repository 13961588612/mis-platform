package com.mis.adminbff.dto.embed;

/**
 * 浏览器进入 ticket-login 时需转给 mis-auth 的边缘头（Cookie Path / 登录日志）。
 */
public record TicketLoginCall(
        String forwardedPrefix,
        String forwardedFor,
        String userAgent
) {
}
