package com.mis.taskflow.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 新增/更新表单定义请求。
 *
 * <p>code 的格式约束与流程定义 code 保持同一套规则：{@code ^[A-Z][A-Z0-9_]{1,63}$}。
 *
 * <p>V149：工作流关联在本请求维护（{@code workflowBindingType} + 对应字段）；
 * 流程定义侧不再写关联。
 *
 * <p>V194 / ADR-023：{@code uiHost=REMOTE} 时须填 {@code ownerApp}+{@code remoteViewPath}；
 * 远程允许 NONE / LOCAL。
 */
public record UpsertFormDefinitionRequest(
        Long categoryId,
        @NotBlank(message = "表单编码不能为空")
        @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,63}$", message = "表单编码须为 ^[A-Z][A-Z0-9_]{1,63}$")
        String code,
        @NotBlank(message = "表单名称不能为空")
        @Size(max = 128, message = "表单名称最长 128 字符")
        String name,
        @Size(max = 2000, message = "说明最长 2000 字符")
        String description,
        String status,
        Integer sortOrder,
        String config,
        /** NONE / LOCAL / EXTERNAL；null 视为 NONE。 */
        String workflowBindingType,
        /** LOCAL 时必填：本地 {@code wf_definition.id}。 */
        Long workflowDefinitionId,
        /** EXTERNAL 时必填。 */
        @Size(max = 64, message = "外部工作流系统编码最长 64 字符")
        String externalWorkflowSystem,
        /** EXTERNAL 时必填。 */
        @Size(max = 256, message = "外部工作流标识最长 256 字符")
        String externalWorkflowRef,
        /** 自动填单 Agent；与 aiSkillId 成对，都空表示关闭。 */
        @Size(max = 64, message = "自动填单 Agent 最长 64 字符")
        String aiAgentId,
        /** 自动填单 Skill；与 aiAgentId 成对。 */
        @Size(max = 128, message = "自动填单 Skill 最长 128 字符")
        String aiSkillId,
        /** SHELL / REMOTE；null 视为 SHELL。 */
        @Size(max = 16, message = "uiHost 最长 16 字符")
        String uiHost,
        /** REMOTE 时必填。 */
        @Size(max = 64, message = "ownerApp 最长 64 字符")
        String ownerApp,
        /** REMOTE 时必填。 */
        @Size(max = 512, message = "remoteViewPath 最长 512 字符")
        String remoteViewPath
) {
    /** 兼容旧调用方（无工作流 / AI / 远程字段）。 */
    public UpsertFormDefinitionRequest(Long categoryId, String code, String name, String description,
                                       String status, Integer sortOrder, String config) {
        this(categoryId, code, name, description, status, sortOrder, config,
                "NONE", null, null, null, null, null, "SHELL", null, null);
    }

    /** 兼容 V173 测试夹具（有绑定与 AI，无远程 UI 字段 → SHELL）。 */
    public UpsertFormDefinitionRequest(Long categoryId, String code, String name, String description,
                                       String status, Integer sortOrder, String config,
                                       String workflowBindingType, Long workflowDefinitionId,
                                       String externalWorkflowSystem, String externalWorkflowRef,
                                       String aiAgentId, String aiSkillId) {
        this(categoryId, code, name, description, status, sortOrder, config,
                workflowBindingType, workflowDefinitionId, externalWorkflowSystem, externalWorkflowRef,
                aiAgentId, aiSkillId, "SHELL", null, null);
    }
}
