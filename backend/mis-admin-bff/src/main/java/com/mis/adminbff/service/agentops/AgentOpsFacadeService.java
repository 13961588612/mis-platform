package com.mis.adminbff.service.agentops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mis.adminbff.client.AgentOpsClient;
import com.mis.adminbff.client.AgentOpsUri;
import com.mis.adminbff.dto.agentops.SessionQuery;
import com.mis.adminbff.dto.agentops.SkillUpsertRequest;
import com.mis.adminbff.dto.iqd.IqdFeedbackRequest;
import com.mis.adminbff.service.KbSubjectProxyService;
import com.mis.adminbff.support.AgentOpsErrorCodes;
import com.mis.adminbff.support.RequestContext;
import com.mis.common.core.exception.BusinessException;
import com.mis.common.core.exception.ResultCode;
import com.mis.common.security.context.LoginUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 智能体运营控制台门面（§4.3 全量透明端点 + 两处 BFF 加工）。
 *
 * <h2>为什么透明端点也走门面而不是 Controller 直连 Client</h2>
 * 透传端点（策略 A，返回 {@link JsonNode}）在 BFF 这层「什么都不做」，但让它们
 * 各自直接依赖 {@link AgentOpsClient} 会把「下游契约」散落到 30 多个 Controller 方法里。
 * 一旦 ai-platform 改路径前缀（历史上确实发生过 {@code /mcp} ↔ {@code /mcp/servers} 的错位），
 * 改动点就从「Client 一处」扩散成「Client + 所有 Controller」。门面把这道边界收口在 Service 层，
 * 真正「什么都不做」的方法集中在这一个文件，未来改路径只动 Client。
 *
 * <h2>本门面承担的加工</h2>
 * <ul>
 *   <li><b>新建技能后懒注册执行码</b>（{@link #createSkill}）：详见
 *       {@code SkillPermissionCodeService} —— 技能一建出来就必须可授权，否则授权页第一次打开
 *       还要等一次补建，体验上像「建完技能点不开授权」。</li>
 *   <li><b>删除技能后级联收码</b>（{@link #deleteSkill}）：对称回收 {@code sys_menu}
 *       执行码按钮与角色菜单关联，避免技能池已删、权限页/系统菜单仍残留。</li>
 *   <li><b>监控总览聚合</b>（{@link #monitorOverview}）：#55 在 SQL 里是<b>一条</b>端点，
 *       但真实数据是三个下游只读接口拼出来的。聚合放在 BFF，前端一次请求拿齐，
 *       而不是并发打三个接口再自己拼 —— 并发失败的竞态、部分的 loading 状态都留给后端处理。</li>
 *   <li><b>新建对话会话注入 {@code user_id}</b>（{@link #createChatSession}）：下游
 *       {@code POST /api/v1/sessions} 强制要求 body {@code user_id}；Web 渠道该字段即为
 *       MIS userId。前端只传 {@code agent_id}，由本门面从登录上下文写入，禁止信任客户端伪造。</li>
 *   <li><b>新建对话会话注入 {@code user_name}</b>（{@link #createChatSession}）：与 {@code user_id}
 *       同源自登录上下文的 username，写入下游以便会话反馈等运营页展示「姓名」。</li>
 *   <li><b>反馈列表回填用户姓名</b>（{@link #listFeedback}）：历史会话可能未落 {@code user_name}，
 *       按 {@code user_id} 批量查 IAM 补齐展示（不写回下游）。</li>
 *   <li><b>会话数据范围</b>（{@link SessionScopeGate}）：有 {@code agent:session:list} 看全部；
 *       仅对话权则强制本人（列表钉死 user_id，详情/消息/删除校验归属）。</li>
 * </ul>
 *
 * <h2>会话列表的分页兜底在门面里做</h2>
 * {@link #listSessions} 接收已校验的 {@link SessionQuery}，在这里归一 {@code page / page_size}
 * （缺省 1 / 20，上限 200）后转成 snake_case 参数表下发给下游。具体理由见
 * {@code SessionQuery} 类注释：分页封顶是运营台流量的全局防线，不该下放给下游去迁就单个前端。
 */
@Service
public class AgentOpsFacadeService {

    private static final Logger log = LoggerFactory.getLogger(AgentOpsFacadeService.class);

    private final AgentOpsClient client;
    private final SkillPermissionCodeService skillPermissionCodeService;
    private final AgentOpsGrantService agentOpsGrantService;
    private final SkillCategoryService skillCategoryService;
    private final KbSubjectProxyService subjectProxyService;
    private final ObjectMapper objectMapper;
    private final SessionScopeGate sessionScopeGate;

    public AgentOpsFacadeService(
            AgentOpsClient client,
            SkillPermissionCodeService skillPermissionCodeService,
            AgentOpsGrantService agentOpsGrantService,
            SkillCategoryService skillCategoryService,
            KbSubjectProxyService subjectProxyService,
            ObjectMapper objectMapper,
            SessionScopeGate sessionScopeGate) {
        this.client = client;
        this.skillPermissionCodeService = skillPermissionCodeService;
        this.agentOpsGrantService = agentOpsGrantService;
        this.skillCategoryService = skillCategoryService;
        this.subjectProxyService = subjectProxyService;
        this.objectMapper = objectMapper;
        this.sessionScopeGate = sessionScopeGate;
    }

    // ==================================================================
    // 技能池 §4.3 #1–#9
    // ==================================================================

    /** #1 技能列表（透传）。 */
    public JsonNode listSkills(Map<String, String> query) {
        return client.listSkills(query);
    }

    /** #2 技能统计（透传）。 */
    public JsonNode skillStats() {
        return client.skillStats();
    }

    /** #3 技能详情（透传）。 */
    public JsonNode getSkill(String skillId) {
        return client.getSkill(skillId);
    }

    /**
     * #4 新建技能（加工：建完即补执行码）。
     *
     * <p>先下创建请求，再 {@code ensureCode}。顺序不能反 —— 下游还没这个技能时补码虽然
     * 不依赖技能实体存在（码挂在 mis-system 菜单树，与 ai-platform 的技能记录解耦），
     * 但「先建技能再补码」能让用户在创建成功的同一页面立刻进授权，
     * 不用等下一次进授权页时再触发懒注册。
     *
     * <p>{@code skillId} 必填由本方法显式校验（{@link SkillUpsertRequest#normalizedId()}
     * 不强制），报错信息比注解式校验更贴合场景。
     *
     * @param request 新建请求
     * @return 下游返回的已建技能（透传）
     */
    public JsonNode createSkill(SkillUpsertRequest request) {
        String skillId = request.normalizedId();
        if (skillId == null) {
            throw new BusinessException(AgentOpsErrorCodes.SKILL_CODE_UNAVAILABLE, "新建技能必须指定 ID");
        }
        JsonNode created = client.createSkill(request);
        // 双调用点其一：技能一建出来就保证可授权（另一处在进入授权页时，兜历史技能）
        skillPermissionCodeService.ensureCode(skillId);
        return created;
    }

    /** #5 编辑技能（透传）。 */
    public JsonNode updateSkill(String skillId, JsonNode body) {
        return client.updateSkill(skillId, body);
    }

    /**
     * #6 删除技能（加工：先删下游，再级联收执行码与角色授权）。
     *
     * <p>顺序与 MCP 下线清理一致：远端 Skill 先删；失败则整体中止，避免「菜单已删、
     * Skill 还在」。Skill 已删后收码失败只打日志不回滚——技能已不存在，菜单孤儿可
     * 由下次删除重试或运维清理。
     */
    public JsonNode deleteSkill(String skillId) {
        JsonNode deleted = client.deleteSkill(skillId);
        try {
            skillCategoryService.unbindSkill(skillId);
        } catch (RuntimeException ex) {
            log.warn("技能已删除，清理分类绑定失败 skillId={}: {}", skillId, ex.toString());
        }
        try {
            Long menuId = skillPermissionCodeService.removeCode(skillId);
            if (menuId != null) {
                agentOpsGrantService.revokeMenuFromAllRoles(menuId);
            }
        } catch (RuntimeException ex) {
            log.warn("技能已删除，级联清理执行码失败 skillId={}: {}", skillId, ex.toString());
        }
        return deleted;
    }

    /** #7 启用技能（透传）。 */
    public JsonNode enableSkill(String skillId) {
        return client.enableSkill(skillId);
    }

    /** #8 停用技能（透传）。 */
    public JsonNode disableSkill(String skillId) {
        return client.disableSkill(skillId);
    }

    /** #9 重建索引（透传）。 */
    public JsonNode reindexSkills() {
        return client.reindexSkills();
    }

    /** 解析 SKILL.md（透传）。 */
    public JsonNode parseSkill(JsonNode body) {
        return client.parseSkill(body);
    }

    /** AI 对话创建技能（C 功能，透传，走 chat 超时）。 */
    public JsonNode builderChat(JsonNode body) {
        return client.builderChat(body);
    }

    // ==================================================================
    // Agent §4.3 #13–#26
    // ==================================================================

    /** #13 Agent 列表（透传）。 */
    public JsonNode listAgents(Map<String, String> query) {
        return client.listAgents(query);
    }

    /** #14 Agent 详情（透传）。 */
    public JsonNode getAgent(String agentId) {
        return client.getAgent(agentId);
    }

    /** #15–#18 生命周期动作（透传）。 */
    public JsonNode agentLifecycle(String agentId, String action) {
        return client.agentLifecycle(agentId, action);
    }

    /** #19 Agent 健康（透传）。 */
    public JsonNode agentHealth(String agentId) {
        return client.agentHealth(agentId);
    }

    /** #20 可用技能（透传，T04 待建）。 */
    public JsonNode listAgentSkills(String agentId) {
        return client.listAgentSkills(agentId);
    }

    /** #21 保存技能绑定（透传，T04 待建）。 */
    public JsonNode saveAgentSkills(String agentId, JsonNode body) {
        return client.saveAgentSkills(agentId, body);
    }

    /** #22 配置文件树（透传，T04 待建）。 */
    public JsonNode configFileTree(String agentId) {
        return client.configFileTree(agentId);
    }

    /**
     * #23 读取配置文件。
     *
     * <p>Spring {@code {*file}} 捕获值带前导 {@code /}（如 {@code /runtime/prompts/system.md}），
     * 下游 {@code resolve_path} 会按绝对路径拒绝；此处剥成相对路径再转发。
     */
    public JsonNode configFileContent(String agentId, String path) {
        return client.configFileContent(agentId, relativeConfigPath(path));
    }

    /**
     * #24 保存配置文件（路径语义同 {@link #configFileContent}）。
     */
    public JsonNode saveConfigFileContent(String agentId, String path, JsonNode body) {
        return client.saveConfigFileContent(agentId, relativeConfigPath(path), body);
    }

    /**
     * 把 Controller {@code {*file}} 捕获的路径规范成下游要求的 POSIX 相对路径。
     */
    static String relativeConfigPath(String path) {
        if (path == null || path.isBlank()) {
            throw new BusinessException(ResultCode.VALIDATION_ERROR, "配置文件路径不能为空");
        }
        String normalized = path.replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        if (normalized.isBlank()) {
            throw new BusinessException(ResultCode.VALIDATION_ERROR, "配置文件路径不能为空");
        }
        return normalized;
    }

    /** #25 读取调度配置（透传，T04 待建）。 */
    public JsonNode getCoordination(String agentId) {
        return client.getCoordination(agentId);
    }

    /** #26 保存调度配置（透传，T04 待建）。 */
    public JsonNode saveCoordination(String agentId, JsonNode body) {
        return client.saveCoordination(agentId, body);
    }

    // ==================================================================
    // 会话与对话 §4.3 #27–#33
    // ==================================================================

    /**
     * #27 会话列表（加工：分页归一）。
     *
     * @param query 已对齐前端字段的查询条件
     * @return 下游会话列表（透传）
     */
    public JsonNode listSessions(SessionQuery query) {
        SessionQuery scoped = sessionScopeGate.enforceListQuery(query);
        Map<String, String> params = AgentOpsUri.of(
                "agent_id", scoped.agentId(),
                "channel", scoped.channel(),
                "user_id", scoped.userId(),
                "keyword", scoped.keyword(),
                "from", scoped.from(),
                "to", scoped.to(),
                "include_empty",
                scoped.includeEmpty() == null ? null : String.valueOf(scoped.includeEmpty()),
                "include_worker_sessions",
                scoped.includeWorkerSessions() == null
                        ? null
                        : String.valueOf(scoped.includeWorkerSessions()),
                "page", scoped.normalizedPage(),
                "page_size", scoped.normalizedPageSize());
        return sessionScopeGate.withScope(
                sessionScopeGate.canManageAllSessions(),
                () -> client.listSessions(params));
    }

    /** #28 会话详情（本人范围时校验归属）。 */
    public JsonNode getSession(String sessionId) {
        return sessionScopeGate.withScope(sessionScopeGate.canManageAllSessions(), () -> {
            JsonNode session = client.getSession(sessionId);
            sessionScopeGate.assertReadable(session);
            return session;
        });
    }

    /** #29 会话消息（本人范围时先校验会话归属）。 */
    public JsonNode sessionMessages(String sessionId, Map<String, String> query) {
        return sessionScopeGate.withScope(sessionScopeGate.canManageAllSessions(), () -> {
            JsonNode session = client.getSession(sessionId);
            sessionScopeGate.assertReadable(session);
            return client.sessionMessages(sessionId, query);
        });
    }

    /** #30 删除会话（无删全部权时仅本人）。 */
    public JsonNode deleteSession(String sessionId) {
        boolean all = sessionScopeGate.canDeleteAllSessions();
        return sessionScopeGate.withScope(all, () -> {
            if (!all) {
                JsonNode session = client.getSession(sessionId);
                sessionScopeGate.assertDeletable(session);
            }
            return client.deleteSession(sessionId);
        });
    }

    /** #31 批量删除（无删全部权时过滤为本人会话）。 */
    public JsonNode batchDeleteSessions(JsonNode body) {
        boolean all = sessionScopeGate.canDeleteAllSessions();
        return sessionScopeGate.withScope(all, () -> {
            if (all || body == null || !body.has("ids") || !body.get("ids").isArray()) {
                return client.batchDeleteSessions(body);
            }
            java.util.List<String> raw = new java.util.ArrayList<>();
            body.get("ids").forEach(n -> {
                if (n != null && n.isTextual()) {
                    raw.add(n.asText());
                } else if (n != null && !n.isNull()) {
                    raw.add(n.asText());
                }
            });
            java.util.List<String> kept = sessionScopeGate.filterDeletableIds(
                    raw, id -> {
                        try {
                            return client.getSession(id);
                        } catch (BusinessException ex) {
                            if (ex.getCode() == ResultCode.NOT_FOUND.getCode()
                                    || (ex.getMessage() != null && ex.getMessage().contains("not found"))) {
                                return null;
                            }
                            throw ex;
                        }
                    });
            if (kept.isEmpty()) {
                ObjectNode empty = objectMapper.createObjectNode();
                empty.put("deleted", 0);
                empty.put("requested", 0);
                return empty;
            }
            ObjectNode filtered = objectMapper.createObjectNode();
            var idsNode = filtered.putArray("ids");
            for (String id : kept) {
                idsNode.add(id);
            }
            return client.batchDeleteSessions(filtered);
        });
    }

    /** A-5 会话最近一轮各阶段耗时（透传，T01 新增）。 */
    public JsonNode getSessionTiming(String sessionId) {
        return client.getSessionTiming(sessionId);
    }

    /** A-6 批量会话耗时（透传，列表「耗时」列用，T01 新增）。 */
    public JsonNode batchSessionTiming(JsonNode body) {
        return client.batchSessionTiming(body);
    }

    // ==================================================================
    // 会话反馈 CF-01 / CF-03 / CF-05
    // ==================================================================

    /**
     * CF-01 会话反馈列表（加工：分页归一 + 参数装配）。
     *
     * <p>分页兜底与 {@link #listSessions} 同款：page 缺省 1、page_size 缺省 20 且封顶 200。
     * 其余条件原样装配，null/空串自动剔除（{@link AgentOpsUri#of}）。操作人/身份不在此组装——
     * 走 {@code AgentOpsTransport} 的登录上下文头透传（X-User-Id / X-Username），
     * 与既有会话端点保持一致。
     *
     * @param rating       反馈方向：up / down；null = 不限
     * @param commentOnly  仅看带说明的反馈；null = 不限
     * @param agentId      按 Agent 过滤；null = 不限
     * @param channel      按渠道过滤；null = 不限
     * @param from         起始时间（ISO-8601）
     * @param to           截止时间（ISO-8601）
     * @param keyword      关键词（评论 / 回答摘要）
     * @param status       处理状态：pending / handled / ignored；null = 不限
     * @param page         页码，从 1 开始
     * @param pageSize     每页条数
     * @return 下游反馈分页（透传）
     */
    public JsonNode listFeedback(
            String rating, Boolean commentOnly, String agentId, String channel,
            String from, String to, String keyword, String status,
            Integer page, Integer pageSize) {
        Map<String, String> params = AgentOpsUri.of(
                "rating", rating,
                "comment_only", commentOnly,
                "agent_id", agentId,
                "channel", channel,
                "from", from,
                "to", to,
                "keyword", keyword,
                "status", status,
                "page", normalizedPage(page),
                "page_size", normalizedPageSize(pageSize));
        JsonNode pageNode = client.listFeedback(params);
        enrichFeedbackUserNames(pageNode);
        return pageNode;
    }

    /**
     * 反馈列表展示增强：{@code user_name} 为空时按 {@code user_id} 查 IAM 回填。
     *
     * <p>历史 Web 会话创建时未落姓名，运营页会只剩编号；补齐仅影响本响应，不写下游。
     */
    private void enrichFeedbackUserNames(JsonNode pageNode) {
        if (pageNode == null || !pageNode.isObject()) {
            return;
        }
        JsonNode items = pageNode.get("items");
        if (items == null || !items.isArray() || items.isEmpty()) {
            return;
        }
        Set<Long> missingIds = new HashSet<>();
        for (JsonNode item : items) {
            if (!(item instanceof ObjectNode row)) {
                continue;
            }
            if (textOrBlank(row, "user_name") != null) {
                continue;
            }
            Long userId = parseLongId(textOrBlank(row, "user_id"));
            if (userId != null) {
                missingIds.add(userId);
            }
        }
        if (missingIds.isEmpty()) {
            return;
        }
        Map<Long, String> names;
        try {
            names = subjectProxyService.userNames(missingIds);
        } catch (Exception e) {
            log.debug("反馈列表回填用户名失败: {}", e.getMessage());
            return;
        }
        if (names == null || names.isEmpty()) {
            return;
        }
        for (JsonNode item : items) {
            if (!(item instanceof ObjectNode row)) {
                continue;
            }
            if (textOrBlank(row, "user_name") != null) {
                continue;
            }
            Long userId = parseLongId(textOrBlank(row, "user_id"));
            if (userId == null) {
                continue;
            }
            String name = names.get(userId);
            if (name != null && !name.isBlank()) {
                row.put("user_name", name);
            }
        }
    }

    private static String textOrBlank(JsonNode node, String field) {
        JsonNode v = node.get(field);
        if (v == null || v.isNull()) {
            return null;
        }
        String text = v.asText();
        return text != null && !text.isBlank() ? text.trim() : null;
    }

    private static Long parseLongId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * CF-05 会话反馈统计（加工：参数装配）。
     *
     * @param from     起始时间（ISO-8601）
     * @param to       截止时间（ISO-8601）
     * @param agentId  按 Agent 过滤；null = 不限
     * @param channel  按渠道过滤；null = 不限
     * @return 下游统计（基础计数 + 按 agent + 按日趋势，透传）
     */
    public JsonNode feedbackStats(String from, String to, String agentId, String channel) {
        Map<String, String> params = AgentOpsUri.of(
                "from", from,
                "to", to,
                "agent_id", agentId,
                "channel", channel);
        return client.feedbackStats(params);
    }

    /**
     * CF-03 标记单条反馈已处理/忽略（透传）。
     *
     * <p>操作人身份经 {@code AgentOpsTransport} 的登录上下文头透传下游，不在 body 里注入——
     * 与 {@code listSessions} 同款口径，禁止信任客户端伪造处理人。
     *
     * @param feedbackId 反馈 id
     * @param body       {@code {status: handled|ignored, note?}}
     * @return 更新后的反馈行（透传）
     */
    public JsonNode processFeedback(String feedbackId, JsonNode body) {
        return client.processFeedback(feedbackId, body);
    }

    /**
     * CF-03 批量标记反馈已处理/忽略（透传）。
     *
     * <p>单次上限 200 由下游裁定；操作人透传语义同 {@link #processFeedback}。
     *
     * @param body {@code {ids[], status, note?}}
     * @return 批量处理结果（透传）
     */
    public JsonNode batchProcessFeedback(JsonNode body) {
        return client.batchProcessFeedback(body);
    }

    /**
     * 用户端评价提交（透传，评价写入链的 BFF 入口，feedback-enhance §2.2）。
     *
     * <p>透传层零加工：{@code agent_id} 由下游会话自动带出（= mis-iqd）；body 原样下发。
     * 操作人/身份经 {@code AgentOpsTransport} 登录上下文头透传（X-User-Id / X-Username），
     * 不在 body 里注入——与既有反馈端点同款口径，禁止信任客户端伪造评价人。
     *
     * @param sessionId 平台会话 UUID（SSE done 帧 sessionId）
     * @param request   {@code {rating, comment?, message_id?, content?}}
     * @return 下游反馈写入结果（透传）
     */
    public JsonNode submitFeedback(String sessionId, IqdFeedbackRequest request) {
        return client.submitFeedback(sessionId, request);
    }

    /**
     * #32 新建对话会话。
     *
     * <p>下游 {@code CreateSessionRequest.user_id} 必填；运营台 Web 对话只提交 {@code agent_id}。
     * 在此用当前登录用户的 MIS {@code userId} / {@code username} 覆盖写入（客户端若带了也不采信），
     * 缺省 {@code channel=web}。
     */
    public JsonNode createChatSession(JsonNode body) {
        ObjectNode payload = body != null && body.isObject()
                ? ((ObjectNode) body).deepCopy()
                : objectMapper.createObjectNode();
        LoginUser user = RequestContext.requireLoginUser();
        if (user.getUserId() == null) {
            throw new BusinessException(ResultCode.UNAUTHORIZED);
        }
        payload.put("user_id", String.valueOf(user.getUserId()));
        String username = user.getUsername();
        if (username != null && !username.isBlank()) {
            payload.put("user_name", username.trim());
        }
        if (!payload.hasNonNull("channel") || payload.get("channel").asText().isBlank()) {
            payload.put("channel", "web");
        }
        return client.createChatSession(payload);
    }

    /** #33 发送对话消息（透传，走 chat 超时）。 */
    public JsonNode sendChatMessage(String sessionId, JsonNode body) {
        return client.sendChatMessage(sessionId, body);
    }

    /** 追加 transcript（透传，只落库）。 */
    public JsonNode appendTranscript(String sessionId, JsonNode body) {
        return client.appendTranscript(sessionId, body);
    }

    /**
     * P0-1 附件上传（透传 ai-platform）。
     *
     * <p>BFF 零加工：{@code MultipartFile} 原样下发下游；登录上下文头由
     * {@code AgentOpsTransport} 透传（X-User-Id / X-Username / Authorization），
     * 不在 body 里注入——与既有会话端点同款口径，禁止信任客户端伪造上传人。
     *
     * @param file 待上传文件
     * @return 下游上传结果（透传）
     */
    public JsonNode uploadFile(MultipartFile file) {
        return client.uploadFile(file);
    }

    /** Copilot 语音转写（透传，音频不落会话附件）。 */
    public JsonNode transcribeSpeech(MultipartFile file, Integer durationMs) {
        return client.transcribeSpeech(file, durationMs);
    }

    // ==================================================================
    // MCP §4.3 #34–#42
    // ==================================================================

    /** #34 MCP 服务器列表（透传）。 */
    public JsonNode listMcpServers() {
        return client.listMcpServers();
    }

    /** #35 MCP 健康（透传）。 */
    public JsonNode mcpHealth() {
        return client.mcpHealth();
    }

    /** #36 MCP 服务器详情（透传）。 */
    public JsonNode getMcpServer(String name) {
        return client.getMcpServer(name);
    }

    /** #37 MCP 工具列表（透传）。 */
    public JsonNode mcpTools(String name) {
        return client.mcpTools(name);
    }

    /** #38 新增 MCP 服务器（透传）。 */
    public JsonNode createMcpServer(JsonNode body) {
        return client.createMcpServer(body);
    }

    /** #39–#41 连接态动作（透传）。 */
    public JsonNode mcpAction(String name, String action) {
        return client.mcpAction(name, action);
    }

    /** #42 手动调用 MCP 工具（透传，高危）。 */
    public JsonNode callMcpTool(String name, JsonNode body) {
        return client.callMcpTool(name, body);
    }

    // ==================================================================
    // Worker Catalog / 调度观测 §4.3 #43–#47
    // ==================================================================

    /** #43 读取 Worker Catalog（透传，T04 待建）。 */
    public JsonNode workerCatalog() {
        return client.workerCatalog();
    }

    /** #44 写回 Worker Catalog（透传，T04 待建）。 */
    public JsonNode saveWorkerCatalog(JsonNode body) {
        return client.saveWorkerCatalog(body);
    }

    /** #45 调度链路追踪（透传，T04 待建）。 */
    public JsonNode dispatchTraces(Map<String, String> query) {
        return client.dispatchTraces(query);
    }

    /** #46 路由日志（透传）。 */
    public JsonNode routeLogs(Map<String, String> query) {
        return client.routeLogs(query);
    }

    /** #47 路由统计（透传）。 */
    public JsonNode routeStats(Map<String, String> query) {
        return client.routeStats(query);
    }

    // ==================================================================
    // 监控与审批 §4.3 #55–#58
    // ==================================================================

    /**
     * #55 监控总览（加工：聚合三个下游只读接口）。
     *
     * <p>SQL 里 #55 是<b>单条</b>端点，但真实数据来自：
     * <ul>
     *   <li>{@code proxyStatus()} —— 反向代理状态；</li>
     *   <li>{@code llmStatus()} —— 大模型网关状态；</li>
     *   <li>{@code adminHealth()} —— agents 运行数等。</li>
     * </ul>
     * 三者任一未实现（下游 404/405）会抛 {@code DownstreamNotImplementedException} → HTTP 501，
     * 此时整条总览 501 是正确行为：总览数据不完整，不该用半截数据伪装成 200。
     *
     * @return {@code {proxy, llm, admin}} 聚合对象
     */
    public JsonNode monitorOverview() {
        ObjectNode root = objectMapper.createObjectNode();
        root.set("proxy", client.proxyStatus());
        root.set("llm", client.llmStatus());
        root.set("admin", client.adminHealth());
        return root;
    }

    /** #56 重置 failover（透传）。 */
    public JsonNode resetFailover(JsonNode body) {
        return client.resetFailover(body);
    }

    /** #57 审批列表（透传，T04 待建）。 */
    public JsonNode listApprovals(Map<String, String> query) {
        return client.listApprovals(query);
    }

    /** #58 审批通过/驳回（透传，T04 待建）。 */
    public JsonNode decideApproval(String approvalId, JsonNode body) {
        return client.decideApproval(approvalId, body);
    }

    // ==================================================================
    // 内部：分页归一（与 SessionQuery 同款兜底，避免反馈列表 page=0 / page_size 越界）
    // ==================================================================

    /**
     * 归一页码，恒 ≥ 1。
     *
     * @param page 原始页码；{@code null} 或 &lt; 1 时回落 1
     * @return 归一后的页码
     */
    private static int normalizedPage(Integer page) {
        return (page == null || page < 1) ? 1 : page;
    }

    /**
     * 归一每页条数，恒落在 [1, 200]。
     *
     * @param pageSize 原始条数；{@code null} 或 &lt; 1 时回落 20，超 200 封顶
     * @return 归一后的条数
     */
    private static int normalizedPageSize(Integer pageSize) {
        if (pageSize == null || pageSize < 1) {
            return 20;
        }
        return Math.min(pageSize, 200);
    }
}
