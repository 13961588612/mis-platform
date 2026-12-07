package com.mis.adminbff.client.model;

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
