package com.mis.taskflow.support;

/**
 * CIP 待办 Outbox {@code biz_execution_task.action_type}。
 */
public final class CipActionTypes {

    public static final String BIZ_TYPE = "CIP";
    public static final String RECEIVE = "CIP_PENDING_RECEIVE";
    public static final String UPDATE = "CIP_PENDING_UPDATE";

    private CipActionTypes() {
    }

    public static boolean isCip(String actionType) {
        return RECEIVE.equals(actionType) || UPDATE.equals(actionType);
    }
}
