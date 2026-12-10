package com.mis.taskflow.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * 业务表单注册表 {@code form_definition}。
 *
 * <p>一条记录 = 一个 {@code formCode} = 前端注册表里的一个组件。后台只管
 * 「哪个 formCode 存在、归哪一类、启用没有」；它长什么样由前端注册表负责，
 * 故此处刻意不存字段 schema（不做低代码设计器）。
 *
 * <p>分类从「父级」改为「属性」：分类独立成表「业务分类表」，表单只以
 * {@link #categoryId} 软引用它（{@code NULL} = 未分类），不再有父子层级。
 *
 * <p>⚠️ 决策 B：DB 中 {@code kind} / {@code parent_id} 两列为<b>软废弃</b>——
 * 物理列仍在（保迁移验收测试原样绿、保回滚），但实体已<b>不再映射</b>，
 * 新行 INSERT 时由 DB 默认值（{@code 'FORM'} / {@code 0}）兜底。业务代码不得重新读写。
 */
@Entity
@Table(name = "form_definition")
public class FormDefinition {

    public static final String STATUS_ENABLED = "ENABLED";
    public static final String STATUS_DISABLED = "DISABLED";

    /** 纯表单，未关联任何工作流。 */
    public static final String BINDING_NONE = "NONE";
    /** 关联本地 {@code wf_definition}。 */
    public static final String BINDING_LOCAL = "LOCAL";
    /** 关联外部工作流系统（运行时对接后续迭代）。 */
    public static final String BINDING_EXTERNAL = "EXTERNAL";

    /** 壳内 React loader（默认）。 */
    public static final String UI_HOST_SHELL = "SHELL";
    /** micro-app 远程子应用（ADR-023）。 */
    public static final String UI_HOST_REMOTE = "REMOTE";

    @Id
    private Long id;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    /** 所属分类（软引用 {@code form_category.id}，无外键）；{@code NULL} = 未分类。 */
    @Column(name = "category_id")
    private Long categoryId;

    /** 表单编码，精确匹配前端注册表 key（大小写敏感），软删后不可复用。 */
    @Column(nullable = false, length = 64)
    private String code;

    /** 中文名，后台展示用。 */
    @Column(nullable = false, length = 128)
    private String name;

    @Column(columnDefinition = "text")
    private String description;

    @Column(nullable = false, length = 16)
    private String status = STATUS_ENABLED;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder = 0;

    /** 预留位：图标/分组/排序权重等。 */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb", nullable = false)
    private String config = "{}";

    /**
     * 工作流关联类型：{@link #BINDING_NONE} / {@link #BINDING_LOCAL} / {@link #BINDING_EXTERNAL}。
     * 真相源在本表；{@code wf_definition.supported_form_codes} 已软废弃。
     */
    @Column(name = "workflow_binding_type", nullable = false, length = 16)
    private String workflowBindingType = BINDING_NONE;

    /** LOCAL 时软引用 {@code wf_definition.id}；其它类型必须为 null。 */
    @Column(name = "workflow_definition_id")
    private Long workflowDefinitionId;

    /** EXTERNAL 时外部系统编码。 */
    @Column(name = "external_workflow_system", length = 64)
    private String externalWorkflowSystem;

    /** EXTERNAL 时外部流程标识。 */
    @Column(name = "external_workflow_ref", length = 256)
    private String externalWorkflowRef;

    /** 自动填单 Agent id；与 {@link #aiSkillId} 成对可空。 */
    @Column(name = "ai_agent_id", length = 64)
    private String aiAgentId;

    /** 自动填单 Skill id；与 {@link #aiAgentId} 成对可空。 */
    @Column(name = "ai_skill_id", length = 128)
    private String aiSkillId;

    /**
     * UI 宿主：{@link #UI_HOST_SHELL} / {@link #UI_HOST_REMOTE}（ADR-023）。
     */
    @Column(name = "ui_host", nullable = false, length = 16)
    private String uiHost = UI_HOST_SHELL;

    /** REMOTE 时对应 {@code sys_app.code}。 */
    @Column(name = "owner_app", length = 64)
    private String ownerApp;

    /**
     * REMOTE 只读路由模板，可含 {@code {formCode}} / {@code {recordId}} / {@code {instanceId}}。
     */
    @Column(name = "remote_view_path", length = 512)
    private String remoteViewPath;

    @Column(nullable = false)
    private Integer deleted = 0;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
    public String getConfig() { return config; }
    public void setConfig(String config) { this.config = config; }
    public String getWorkflowBindingType() { return workflowBindingType; }
    public void setWorkflowBindingType(String workflowBindingType) { this.workflowBindingType = workflowBindingType; }
    public Long getWorkflowDefinitionId() { return workflowDefinitionId; }
    public void setWorkflowDefinitionId(Long workflowDefinitionId) { this.workflowDefinitionId = workflowDefinitionId; }
    public String getExternalWorkflowSystem() { return externalWorkflowSystem; }
    public void setExternalWorkflowSystem(String externalWorkflowSystem) { this.externalWorkflowSystem = externalWorkflowSystem; }
    public String getExternalWorkflowRef() { return externalWorkflowRef; }
    public void setExternalWorkflowRef(String externalWorkflowRef) { this.externalWorkflowRef = externalWorkflowRef; }
    public String getAiAgentId() { return aiAgentId; }
    public void setAiAgentId(String aiAgentId) { this.aiAgentId = aiAgentId; }
    public String getAiSkillId() { return aiSkillId; }
    public void setAiSkillId(String aiSkillId) { this.aiSkillId = aiSkillId; }
    public String getUiHost() { return uiHost; }
    public void setUiHost(String uiHost) { this.uiHost = uiHost; }
    public String getOwnerApp() { return ownerApp; }
    public void setOwnerApp(String ownerApp) { this.ownerApp = ownerApp; }
    public String getRemoteViewPath() { return remoteViewPath; }
    public void setRemoteViewPath(String remoteViewPath) { this.remoteViewPath = remoteViewPath; }
    public Integer getDeleted() { return deleted; }
    public void setDeleted(Integer deleted) { this.deleted = deleted; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
