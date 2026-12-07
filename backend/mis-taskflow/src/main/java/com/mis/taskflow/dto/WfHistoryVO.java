package com.mis.taskflow.dto;

import java.time.LocalDateTime;

public record WfHistoryVO(
        String id,
        String nodeCode,
        /** 定义节点名称；读详情时按 definition 回填，历史表不落库。 */
        String nodeName,
        String operatorId,
        String operatorName,
        String operation,
        String fromNode,
        String toNode,
        String comment,
        LocalDateTime createdAt
) {
}
