package com.mis.adminbff.client.model;

import java.time.LocalDateTime;

public record WfHistoryVO(
        String id, String nodeCode, String nodeName, String operatorId, String operatorName, String operation,
        String fromNode, String toNode, String comment, LocalDateTime createdAt) {
}
