package com.mis.taskflow.dto;

/**
 * OA 待办异常 / 对账缺口一行。
 *
 * @param kind {@code RECEIVE_MISSING} 应推未达；{@code UPDATE_MISSING} 应办未回写；{@code NO_PHONE} 缺手机号
 * @param canPush 是否允许补推送 OA 待办（仅本地未办且有手机号）
 * @param blockReason 不允许补推时的原因
 */
public record CipGapVO(
        String kind,
        String sysTaskId,
        String status,
        String bizTitle,
        String assigneeId,
        String assigneeName,
        String errorMsg,
        boolean canPush,
        String blockReason
) {
}
