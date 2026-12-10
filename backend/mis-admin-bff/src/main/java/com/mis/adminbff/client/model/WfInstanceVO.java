package com.mis.adminbff.client.model;

import java.time.LocalDateTime;

public record WfInstanceVO(
        String id, String definitionCode, String startedFormCode, String businessType, String businessId,
        String status, String initiatorId, String initiatorName, String initiatorOrgName,
        String currentNodeCode, String currentNodeName,
        String progress, String postProcessStatus, Integer postRetryCount, LocalDateTime createdAt,
        LocalDateTime completedAt, String appCode, String title, String formData,
        /** 关联 form_record.id；远程嵌挂优先用此作 recordId。 */
        String formRecordId) {
}
