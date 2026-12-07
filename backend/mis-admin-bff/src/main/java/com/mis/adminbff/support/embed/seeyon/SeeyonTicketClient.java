package com.mis.adminbff.support.embed.seeyon;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mis.adminbff.config.EmbedIdentityProperties.TicketHostConfig;
import com.mis.adminbff.support.AgentOpsErrorCodes;
import com.mis.adminbff.support.embed.ticket.ExternalTicketIdentity;
import com.mis.adminbff.support.embed.ticket.TicketFingerprint;
import com.mis.common.core.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.util.UriUtils;
import io.netty.channel.ChannelOption;
import reactor.netty.http.client.HttpClient;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 致远 A8 ticket-pull 出站客户端。
 *
 * <p>{@code auth-mode=babaiban}（{@code mis.embed.sso-hosts}，对齐 auth-service
 * {@code /seeyon/rest/babaiban/auth/{tokenId}}）：GET 一次拿到 {@code user.telNumber} / {@code loginName}。
 *
 * <p>{@code auth-mode=handshake}（{@code mis.embed.ticket-hosts}，embed CIP ticket）：
 * <ol>
 *   <li>GET {@code /seeyon/thirdpartyController.do?ticket=} → 正文登录名（优先）/ 头 LoginName、MemberId</li>
 *   <li>POST {@code /seeyon/rest/token} → REST token</li>
 *   <li>GET {@code /seeyon/rest/orgMember/{memberId}}，失败再 {@code ?loginName=} → telNumber</li>
 * </ol>
 *
 * <p>日志只记 ticket 指纹、耗时、HTTP 状态与关键头是否存在；不落 ticket 明文、REST 密码、手机号明文。
 *
 * <p>仅保留单一构造器，供 Spring 构造器注入（多构造器且无 {@code @Autowired} 时会落到无参构造并启动失败）。
 */
@Component
public class SeeyonTicketClient {

    private static final Logger log = LoggerFactory.getLogger(SeeyonTicketClient.class);

    private final ObjectMapper objectMapper;
    private final AtomicReference<CachedRestToken> cachedToken = new AtomicReference<>();

    public SeeyonTicketClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 验票并取手机号。
     *
     * @throws BusinessException 40102 验票失败；50301 上游不可达
     */
    public ExternalTicketIdentity resolve(String hostId, String ticket, TicketHostConfig config) {
        String fp = TicketFingerprint.of(ticket);
        long t0 = System.currentTimeMillis();
        log.info("seeyon ticket resolve start: hostId={}, ticketFp={}, baseUrl={}",
                hostId, fp, sanitizeBaseUrl(config.getBaseUrl()));

        if (config.isBabaiban()) {
            return resolveBabaiban(hostId, ticket, fp, t0, config);
        }

        HandshakeResult handshake = handshake(hostId, ticket, fp, config);
        String restToken = obtainRestToken(hostId, fp, config);
        MemberPhone member = fetchMemberPhone(
                hostId, fp, handshake.loginName(), handshake.memberId(), restToken, config);

        String externalUserId = !isBlank(handshake.loginName())
                ? handshake.loginName()
                : handshake.memberId();
        if (isBlank(externalUserId)) {
            log.warn("seeyon ticket resolve fail: hostId={}, ticketFp={}, reason=no_external_user_id, elapsedMs={}",
                    hostId, fp, System.currentTimeMillis() - t0);
            throw new BusinessException(AgentOpsErrorCodes.EMBED_TICKET_INVALID, "外部 ticket 无效");
        }
        if (isBlank(member.telNumber())) {
            log.warn("seeyon ticket resolve fail: hostId={}, ticketFp={}, loginName={}, reason=no_tel_number, elapsedMs={}",
                    hostId, fp, maskLogin(handshake.loginName()), System.currentTimeMillis() - t0);
            throw new BusinessException(AgentOpsErrorCodes.EMBED_TICKET_INVALID, "外部 ticket 无效");
        }

        log.info("seeyon ticket resolve ok: hostId={}, ticketFp={}, loginName={}, memberIdPresent={}, "
                        + "phonePresent=true, elapsedMs={}",
                hostId, fp, maskLogin(handshake.loginName()),
                !isBlank(handshake.memberId()), System.currentTimeMillis() - t0);

        return new ExternalTicketIdentity(
                externalUserId.trim(),
                blankToNull(handshake.loginName()),
                blankToNull(handshake.memberId()),
                member.telNumber().trim(),
                blankToNull(member.name()));
    }

    /**
     * GET {@code {base}/seeyon/rest/babaiban/auth/{tokenId}}，解析 auth-service 同款 JSON。
     */
    private ExternalTicketIdentity resolveBabaiban(
            String hostId, String ticket, String fp, long t0, TicketHostConfig config) {
        String path = config.getBabaibanAuthPath();
        if (path == null || !path.contains("{tokenId}")) {
            log.warn("seeyon babaiban path invalid: hostId={}, ticketFp={}", hostId, fp);
            throw new BusinessException(AgentOpsErrorCodes.EMBED_TICKET_INVALID, "外部 ticket 无效");
        }
        String encoded = UriUtils.encodePathSegment(ticket, java.nio.charset.StandardCharsets.UTF_8);
        String url = trimSlash(config.getBaseUrl()) + path.replace("{tokenId}", encoded);
        log.info("seeyon babaiban request: hostId={}, ticketFp={}, path={}",
                hostId, fp, path.replace("{tokenId}", "***"));
        try {
            WebClient client = buildClient(config);
            String raw = client.get()
                    .uri(url)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block(Duration.ofMillis(config.getReadTimeoutMs() + 1_000L));
            ExternalTicketIdentity identity = parseBabaibanBody(raw, hostId, fp);
            log.info("seeyon babaiban ok: hostId={}, ticketFp={}, loginName={}, phonePresent=true, elapsedMs={}",
                    hostId, fp, maskLogin(identity.loginName()), System.currentTimeMillis() - t0);
            return identity;
        } catch (BusinessException ex) {
            throw ex;
        } catch (WebClientResponseException ex) {
            log.warn("seeyon babaiban http error: hostId={}, ticketFp={}, status={}, elapsedMs={}",
                    hostId, fp, ex.getStatusCode().value(), System.currentTimeMillis() - t0);
            throw new BusinessException(AgentOpsErrorCodes.EMBED_TICKET_INVALID, "外部 ticket 无效");
        } catch (WebClientRequestException | IllegalStateException ex) {
            log.warn("seeyon babaiban upstream error: hostId={}, ticketFp={}, type={}, msg={}, elapsedMs={}",
                    hostId, fp, ex.getClass().getSimpleName(), safeMsg(ex), System.currentTimeMillis() - t0);
            throw upstream(hostId, fp, "babaiban_upstream");
        } catch (Exception ex) {
            log.warn("seeyon babaiban unexpected: hostId={}, ticketFp={}, type={}, msg={}, elapsedMs={}",
                    hostId, fp, ex.getClass().getSimpleName(), safeMsg(ex), System.currentTimeMillis() - t0);
            throw upstream(hostId, fp, "babaiban_unexpected");
        }
    }

    /** 解析 babaiban JSON；包内单测用。 */
    ExternalTicketIdentity parseBabaibanBody(String raw, String hostId, String fp) {
        try {
            JsonNode root = objectMapper.readTree(raw == null || raw.isBlank() ? "{}" : raw);
            String success = text(root, "success");
            if (!"true".equalsIgnoreCase(success)) {
                log.warn("seeyon babaiban rejected: hostId={}, ticketFp={}, success={}",
                        hostId, fp, success == null ? "" : success);
                throw new BusinessException(AgentOpsErrorCodes.EMBED_TICKET_INVALID, "外部 ticket 无效");
            }
            JsonNode user = root.get("user");
            if (user == null || user.isNull() || user.isMissingNode()) {
                log.warn("seeyon babaiban missing user: hostId={}, ticketFp={}", hostId, fp);
                throw new BusinessException(AgentOpsErrorCodes.EMBED_TICKET_INVALID, "外部 ticket 无效");
            }
            String tel = text(user, "telNumber");
            String loginName = text(user, "loginName");
            String memberId = text(user, "id");
            String code = text(user, "code");
            String name = text(user, "name");
            if (isBlank(tel)) {
                log.warn("seeyon babaiban no telNumber: hostId={}, ticketFp={}", hostId, fp);
                throw new BusinessException(AgentOpsErrorCodes.EMBED_TICKET_INVALID, "外部 ticket 无效");
            }
            String externalUserId = firstNonBlank(loginName, memberId, code);
            if (isBlank(externalUserId)) {
                log.warn("seeyon babaiban no externalUserId: hostId={}, ticketFp={}", hostId, fp);
                throw new BusinessException(AgentOpsErrorCodes.EMBED_TICKET_INVALID, "外部 ticket 无效");
            }
            return new ExternalTicketIdentity(
                    externalUserId,
                    blankToNull(loginName),
                    blankToNull(memberId),
                    tel,
                    blankToNull(name));
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("seeyon babaiban parse error: hostId={}, ticketFp={}, type={}",
                    hostId, fp, ex.getClass().getSimpleName());
            throw new BusinessException(AgentOpsErrorCodes.EMBED_TICKET_INVALID, "外部 ticket 无效");
        }
    }

    private HandshakeResult handshake(String hostId, String ticket, String fp, TicketHostConfig config) {
        String base = trimSlash(config.getBaseUrl());
        long t0 = System.currentTimeMillis();
        log.info("seeyon handshake request: hostId={}, ticketFp={}, path=/seeyon/thirdpartyController.do",
                hostId, fp);
        try {
            WebClient client = buildClient(config);
            ResponseEntity<String> entity = client.get()
                    .uri(base + "/seeyon/thirdpartyController.do?ticket={ticket}", ticket)
                    .exchangeToMono(resp -> resp.toEntity(String.class))
                    .block(Duration.ofMillis(config.getReadTimeoutMs() + 1_000L));

            if (entity == null) {
                log.warn("seeyon handshake empty response: hostId={}, ticketFp={}, elapsedMs={}",
                        hostId, fp, System.currentTimeMillis() - t0);
                throw upstream(hostId, fp, "handshake_empty");
            }

            String contentType = entity.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE);
            String rawBody = entity.getBody();
            log.info("seeyon handshake meta: hostId={}, ticketFp={}, httpStatus={}, contentType={}, bodyLen={}",
                    hostId, fp, entity.getStatusCode().value(),
                    contentType == null ? "" : contentType,
                    rawBody == null ? 0 : rawBody.length());
            log.debug("seeyon handshake raw dump: hostId={}, ticketFp={}, httpStatus={}, headers={}, body={}",
                    hostId, fp, entity.getStatusCode().value(),
                    dumpHeaders(entity.getHeaders()),
                    dumpBody(rawBody));

            HandshakeResult parsed = parseHandshakeIdentity(entity.getHeaders(), entity.getBody());
            log.info("seeyon handshake response: hostId={}, ticketFp={}, httpStatus={}, "
                            + "loginSource={}, headerLogin={}, bodyLogin={}, memberId={}, "
                            + "hasMemberName={}, headerNames={}, elapsedMs={}",
                    hostId, fp, entity.getStatusCode().value(),
                    parsed.loginSource(),
                    maskLogin(parsed.headerLogin()),
                    maskLogin(parsed.bodyLogin()),
                    maskLogin(parsed.memberId()),
                    !isBlank(parsed.memberName()),
                    entity.getHeaders().keySet(), System.currentTimeMillis() - t0);

            if (isBlank(parsed.loginName()) && isBlank(parsed.memberId())) {
                log.warn("seeyon handshake missing identity: hostId={}, ticketFp={}", hostId, fp);
                throw new BusinessException(AgentOpsErrorCodes.EMBED_TICKET_INVALID, "外部 ticket 无效");
            }
            return parsed;
        } catch (BusinessException ex) {
            throw ex;
        } catch (WebClientResponseException ex) {
            log.warn("seeyon handshake http error: hostId={}, ticketFp={}, status={}, elapsedMs={}",
                    hostId, fp, ex.getStatusCode().value(), System.currentTimeMillis() - t0);
            log.debug("seeyon handshake http error dump: hostId={}, ticketFp={}, status={}, headers={}, body={}",
                    hostId, fp, ex.getStatusCode().value(),
                    dumpHeaders(ex.getHeaders()),
                    dumpBody(ex.getResponseBodyAsString()));
            throw new BusinessException(AgentOpsErrorCodes.EMBED_TICKET_INVALID, "外部 ticket 无效");
        } catch (WebClientRequestException | IllegalStateException ex) {
            log.warn("seeyon handshake upstream error: hostId={}, ticketFp={}, type={}, msg={}, elapsedMs={}",
                    hostId, fp, ex.getClass().getSimpleName(), safeMsg(ex), System.currentTimeMillis() - t0);
            throw upstream(hostId, fp, "handshake_upstream");
        } catch (Exception ex) {
            log.warn("seeyon handshake unexpected: hostId={}, ticketFp={}, type={}, msg={}, elapsedMs={}",
                    hostId, fp, ex.getClass().getSimpleName(), safeMsg(ex), System.currentTimeMillis() - t0);
            throw upstream(hostId, fp, "handshake_unexpected");
        }
    }

    private String obtainRestToken(String hostId, String fp, TicketHostConfig config) {
        CachedRestToken cached = cachedToken.get();
        long now = System.currentTimeMillis();
        // REST token 官方约 15min；缓存 10min 留余量
        if (cached != null
                && cached.hostId().equals(hostId)
                && cached.baseUrl().equals(config.getBaseUrl())
                && cached.expiresAtMs() > now + 30_000L) {
            log.debug("seeyon rest token cache hit: hostId={}, ticketFp={}", hostId, fp);
            return cached.token();
        }

        String url = trimSlash(config.getBaseUrl()) + "/seeyon/rest/token";
        long t0 = System.currentTimeMillis();
        log.info("seeyon rest/token request: hostId={}, ticketFp={}, user={}",
                hostId, fp, maskLogin(config.getRestUsername()));
        try {
            Map<String, String> body = new HashMap<>();
            body.put("userName", config.getRestUsername());
            body.put("password", config.getRestPassword());

            WebClient client = buildClient(config);
            String raw = client.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block(Duration.ofMillis(config.getReadTimeoutMs() + 1_000L));

            String tokenId = parseTokenId(raw);
            if (isBlank(tokenId) || "-1".equals(tokenId)) {
                log.warn("seeyon rest/token rejected: hostId={}, ticketFp={}, elapsedMs={}",
                        hostId, fp, System.currentTimeMillis() - t0);
                throw new BusinessException(AgentOpsErrorCodes.EMBED_TICKET_INVALID, "外部 ticket 无效");
            }

            cachedToken.set(new CachedRestToken(
                    hostId, config.getBaseUrl(), tokenId, now + 10 * 60_000L));
            log.info("seeyon rest/token ok: hostId={}, ticketFp={}, tokenFp={}, elapsedMs={}",
                    hostId, fp, TicketFingerprint.of(tokenId), System.currentTimeMillis() - t0);
            return tokenId;
        } catch (BusinessException ex) {
            throw ex;
        } catch (WebClientResponseException ex) {
            log.warn("seeyon rest/token http error: hostId={}, ticketFp={}, status={}, elapsedMs={}",
                    hostId, fp, ex.getStatusCode().value(), System.currentTimeMillis() - t0);
            cachedToken.set(null);
            throw upstream(hostId, fp, "rest_token_http");
        } catch (WebClientRequestException | IllegalStateException ex) {
            log.warn("seeyon rest/token upstream error: hostId={}, ticketFp={}, type={}, msg={}, elapsedMs={}",
                    hostId, fp, ex.getClass().getSimpleName(), safeMsg(ex), System.currentTimeMillis() - t0);
            cachedToken.set(null);
            throw upstream(hostId, fp, "rest_token_upstream");
        } catch (Exception ex) {
            log.warn("seeyon rest/token unexpected: hostId={}, ticketFp={}, type={}, msg={}, elapsedMs={}",
                    hostId, fp, ex.getClass().getSimpleName(), safeMsg(ex), System.currentTimeMillis() - t0);
            cachedToken.set(null);
            throw upstream(hostId, fp, "rest_token_unexpected");
        }
    }

    private MemberPhone fetchMemberPhone(
            String hostId, String fp, String loginName, String memberId,
            String restToken, TicketHostConfig config) {
        if (isBlank(loginName) && isBlank(memberId)) {
            log.warn("seeyon orgMember skipped: hostId={}, ticketFp={}, reason=no_identity", hostId, fp);
            throw new BusinessException(AgentOpsErrorCodes.EMBED_TICKET_INVALID, "外部 ticket 无效");
        }
        // 头 LoginName 在部分现场是人员编码，不是协同登录名；优先按 MemberId 取人。
        if (!isBlank(memberId)) {
            MemberPhone byId = getOrgMember(hostId, fp, restToken, config,
                    "/seeyon/rest/orgMember/" + encodePath(memberId), "memberId");
            if (byId != null && !isBlank(byId.telNumber())) {
                return byId;
            }
        }
        if (!isBlank(loginName)) {
            MemberPhone byQuery = getOrgMember(hostId, fp, restToken, config,
                    "/seeyon/rest/orgMember?loginName=" + encodeQuery(loginName), "loginNameQuery");
            if (byQuery != null && !isBlank(byQuery.telNumber())) {
                return byQuery;
            }
            MemberPhone byPath = getOrgMember(hostId, fp, restToken, config,
                    "/seeyon/rest/orgMember/" + encodePath(loginName), "loginNamePath");
            if (byPath != null && !isBlank(byPath.telNumber())) {
                return byPath;
            }
            if (byQuery != null) {
                return byQuery;
            }
            if (byPath != null) {
                return byPath;
            }
        }
        return new MemberPhone(null, null);
    }

    private MemberPhone getOrgMember(
            String hostId, String fp, String restToken, TicketHostConfig config,
            String pathAndQuery, String lookup) {
        String url = trimSlash(config.getBaseUrl()) + pathAndQuery;
        long t0 = System.currentTimeMillis();
        log.info("seeyon orgMember request: hostId={}, ticketFp={}, lookup={}", hostId, fp, lookup);
        try {
            WebClient client = buildClient(config);
            String raw = client.get()
                    .uri(url)
                    .header("token", restToken)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block(Duration.ofMillis(config.getReadTimeoutMs() + 1_000L));
            MemberPhone member = parseOrgMemberBody(raw);
            log.info("seeyon orgMember response: hostId={}, ticketFp={}, lookup={}, "
                            + "hasTelNumber={}, hasName={}, fieldNames={}, elapsedMs={}",
                    hostId, fp, lookup, !isBlank(member.telNumber()), !isBlank(member.name()),
                    member.fieldNames(), System.currentTimeMillis() - t0);
            return member;
        } catch (WebClientResponseException ex) {
            if (ex.getStatusCode().value() == 401) {
                cachedToken.set(null);
                log.warn("seeyon orgMember 401 (token stale): hostId={}, ticketFp={}, lookup={}, elapsedMs={}",
                        hostId, fp, lookup, System.currentTimeMillis() - t0);
                throw upstream(hostId, fp, "org_member_http");
            }
            log.warn("seeyon orgMember http error: hostId={}, ticketFp={}, lookup={}, status={}, elapsedMs={}",
                    hostId, fp, lookup, ex.getStatusCode().value(), System.currentTimeMillis() - t0);
            return new MemberPhone(null, null, "");
        } catch (WebClientRequestException | IllegalStateException ex) {
            log.warn("seeyon orgMember upstream error: hostId={}, ticketFp={}, lookup={}, type={}, msg={}, elapsedMs={}",
                    hostId, fp, lookup, ex.getClass().getSimpleName(), safeMsg(ex),
                    System.currentTimeMillis() - t0);
            throw upstream(hostId, fp, "org_member_upstream");
        } catch (Exception ex) {
            log.warn("seeyon orgMember unexpected: hostId={}, ticketFp={}, lookup={}, type={}, msg={}, elapsedMs={}",
                    hostId, fp, lookup, ex.getClass().getSimpleName(), safeMsg(ex),
                    System.currentTimeMillis() - t0);
            throw upstream(hostId, fp, "org_member_unexpected");
        }
    }

    HandshakeResult parseHandshakeIdentity(HttpHeaders headers, String body) {
        String headerLogin = firstHeader(headers, "LoginName", "loginName", "loginname");
        String memberId = firstHeader(headers, "MemberId", "memberId", "memberid");
        String memberName = firstHeader(headers, "MemberName", "memberName", "membername");
        String bodyLogin = plainLogin(body);
        String loginName;
        String source;
        if (!isBlank(bodyLogin)) {
            loginName = bodyLogin;
            source = bodyLogin.equals(headerLogin) ? "header_and_body" : "body";
        } else {
            loginName = headerLogin;
            source = "header";
        }
        return new HandshakeResult(
                blankToNull(loginName),
                blankToNull(memberId),
                blankToNull(memberName),
                source,
                blankToNull(headerLogin),
                blankToNull(bodyLogin));
    }

    MemberPhone parseOrgMemberBody(String raw) throws Exception {
        JsonNode root = objectMapper.readTree(raw == null || raw.isBlank() ? "{}" : raw);
        JsonNode node = unwrapMember(root);
        String tel = firstPhone(node);
        String name = firstText(node, "name", "memberName");
        return new MemberPhone(blankToNull(tel), blankToNull(name), fieldNames(node));
    }

    private WebClient buildClient(TicketHostConfig config) {
        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, config.getConnectTimeoutMs())
                .responseTimeout(Duration.ofMillis(config.getReadTimeoutMs()));
        // 不复用 plain builder 的长超时连接池语义；每次按宿主超时新建
        return WebClient.builder()
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .build();
    }

    private String parseTokenId(String raw) throws Exception {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        JsonNode node = objectMapper.readTree(raw);
        if (node.has("id") && !node.get("id").isNull()) {
            return node.get("id").asText();
        }
        return null;
    }

    private static BusinessException upstream(String hostId, String fp, String reason) {
        log.warn("seeyon upstream unavailable: hostId={}, ticketFp={}, reason={}", hostId, fp, reason);
        return new BusinessException(AgentOpsErrorCodes.DOWNSTREAM_UNAVAILABLE, "外部验票服务不可用");
    }

    private static String firstHeader(HttpHeaders headers, String... names) {
        for (String name : names) {
            String v = headers.getFirst(name);
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return null;
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.has(field) || node.get(field).isNull()) {
            return null;
        }
        String v = node.get(field).asText();
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static String dumpHeaders(HttpHeaders headers) {
        if (headers == null || headers.isEmpty()) {
            return "{}";
        }
        StringBuilder sb = new StringBuilder("{");
        headers.forEach((name, values) -> {
            if (sb.length() > 1) {
                sb.append("; ");
            }
            sb.append(name).append('=');
            if (values == null || values.isEmpty()) {
                sb.append("");
                return;
            }
            String joined = String.join(",", values);
            sb.append(redactTicket(joined));
        });
        sb.append('}');
        return sb.toString();
    }

    private static String dumpBody(String body) {
        if (body == null) {
            return "<null>";
        }
        return redactTicket(body);
    }

    private static String redactTicket(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        return raw.replaceAll("(?i)(ticket|tokenId|BABAIBAN_TOKEN)=[^&\\s;]+", "$1=***");
    }

    private static String encodeQuery(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String encodePath(String value) {
        return UriUtils.encodePathSegment(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    static String plainLogin(String body) {
        if (body == null) {
            return null;
        }
        String t = body.trim();
        if (t.isEmpty() || t.length() > 80) {
            return null;
        }
        String lower = t.toLowerCase();
        if (lower.startsWith("<") || lower.startsWith("{") || lower.startsWith("[")
                || lower.contains("html") || t.contains("\n") || t.contains("\r") || t.contains(" ")) {
            return null;
        }
        return t;
    }

    private static JsonNode unwrapMember(JsonNode root) {
        if (root == null || root.isNull() || root.isMissingNode()) {
            return root;
        }
        if (looksLikeMember(root)) {
            return root;
        }
        if (root.has("data")) {
            JsonNode data = root.get("data");
            if (data != null && data.isArray() && data.size() > 0) {
                return unwrapMember(data.get(0));
            }
            if (data != null && data.isObject()) {
                return unwrapMember(data);
            }
        }
        if (root.isArray() && root.size() > 0) {
            return unwrapMember(root.get(0));
        }
        return root;
    }

    private static boolean looksLikeMember(JsonNode node) {
        return node != null && node.isObject()
                && (node.has("telNumber") || node.has("telnumber") || node.has("loginName")
                || node.has("name") || node.has("id") || node.has("code"));
    }

    private static String firstPhone(JsonNode node) {
        String tel = firstText(node, "telNumber", "telnumber");
        if (!isBlank(tel)) {
            return tel;
        }
        if (node != null && node.has("properties") && node.get("properties").isObject()) {
            return firstText(node.get("properties"), "telnumber", "telNumber");
        }
        return null;
    }

    private static String firstText(JsonNode node, String... fields) {
        if (node == null || fields == null) {
            return null;
        }
        for (String field : fields) {
            String v = text(node, field);
            if (!isBlank(v)) {
                return v;
            }
        }
        return null;
    }

    private static String fieldNames(JsonNode node) {
        if (node == null || !node.isObject()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        node.fieldNames().forEachRemaining(name -> {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(name);
        });
        return sb.toString();
    }

    private static String trimSlash(String base) {
        if (base == null) {
            return "";
        }
        String t = base.trim();
        while (t.endsWith("/")) {
            t = t.substring(0, t.length() - 1);
        }
        return t;
    }

    private static String sanitizeBaseUrl(String baseUrl) {
        return trimSlash(baseUrl);
    }

    private static String maskLogin(String login) {
        if (login == null || login.isBlank()) {
            return "";
        }
        if (login.length() <= 2) {
            return "**";
        }
        return login.charAt(0) + "****" + login.charAt(login.length() - 1);
    }

    private static String safeMsg(Throwable ex) {
        String m = ex.getMessage();
        if (m == null) {
            return "";
        }
        // 避免偶发把 URL query（含 ticket）打进日志
        String cleaned = m.replaceAll("(?i)(ticket|tokenId|BABAIBAN_TOKEN)=[^&\\s]+", "$1=***");
        return cleaned.substring(0, Math.min(cleaned.length(), 200));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String blankToNull(String s) {
        return isBlank(s) ? null : s.trim();
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String v : values) {
            if (!isBlank(v)) {
                return v.trim();
            }
        }
        return null;
    }

    record HandshakeResult(
            String loginName,
            String memberId,
            String memberName,
            String loginSource,
            String headerLogin,
            String bodyLogin) {
    }

    record MemberPhone(String telNumber, String name, String fieldNames) {
        MemberPhone(String telNumber, String name) {
            this(telNumber, name, "");
        }
    }

    private record CachedRestToken(String hostId, String baseUrl, String token, long expiresAtMs) {
    }
}
