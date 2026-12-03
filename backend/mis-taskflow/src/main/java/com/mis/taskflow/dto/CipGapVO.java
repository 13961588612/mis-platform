package com.mis.taskflow.dto;

/**
 * CIP 对账缺口一行。
 *
 * @param kind {@code RECEIVE_MISSING} 应推未达；{@code UPDATE_MISSING} 应办未回写；{@code NO_PHONE} 缺手机号
 */
public record CipGapVO(
        String kind,
        String sysTaskId,
        String status,
        String bizTitle,
        String assigneeId
) {
}
