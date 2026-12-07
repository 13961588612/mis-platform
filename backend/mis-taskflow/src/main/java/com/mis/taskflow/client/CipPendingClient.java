package com.mis.taskflow.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mis.taskflow.config.CipProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 致远 CIP 待办 REST：换 token、{@code receive}、{@code updatePendingState}。
 *
 * <p>token 用 POST {@code /seeyon/rest/token} JSON（与 BFF {@code SeeyonTicketClient} 一致）。
 * 日志不落 REST 密码、token 明文、手机号明文。
 */
@Component
@EnableConfigurationProperties(CipProperties.class)
public class CipPendingClient {

    private static final Logger log = LoggerFactory.getLogger(CipPendingClient.class);

    private final CipProperties properties;
    private final ObjectMapper objectMapper;
    private final AtomicReference<CachedToken> cached = new AtomicReference<>();

    public CipPendingClient(CipProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public void receive(Map<String, Object> payload) {
        postPending("/seeyon/rest/thirdpartyPending/receive", payload, "cip_pending_receive");
    }

    public void updateState(Map<String, Object> payload) {
        postPending("/seeyon/rest/thirdpartyPending/updatePendingState", payload, "cip_pending_update");
    }

    private void postPending(String path, Map<String, Object> payload, String logKey) {
        String token = obtainToken();
        String url = trimSlash(properties.getOaBaseUrl()) + path + "?token=" + token;
        String taskId = payload == null ? "" : String.valueOf(payload.getOrDefault("taskId", ""));
        long t0 = System.currentTimeMillis();
        log.info("{} request taskId={} path={} registerCodePresent={} receiverPresent={} hasUrl={} state={}",
                logKey, taskId, path,
                hasText(payload, "registerCode"),
                hasText(payload, "noneBindingReceiver"),
                hasText(payload, "url"),
                payload == null ? "" : String.valueOf(payload.getOrDefault("state", "")));
        try {
            String raw = client().post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload == null ? Map.of() : payload)
                    .retrieve()
                    .body(String.class);
            assertCipOk(raw);
            log.info("{} ok taskId={} elapsedMs={}", logKey, taskId, System.currentTimeMillis() - t0);
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 401) {
                cached.set(null);
            }
            log.warn("cip_pending_fail {} http taskId={} status={} body={} elapsedMs={}",
                    logKey, taskId, ex.getStatusCode().value(),
                    truncate(ex.getResponseBodyAsString(), 300), System.currentTimeMillis() - t0);
            throw new IllegalStateException("CIP " + logKey + " HTTP " + ex.getStatusCode().value());
        } catch (IllegalStateException ex) {
            log.warn("cip_pending_fail {} biz taskId={} msg={} elapsedMs={}",
                    logKey, taskId, truncate(ex.getMessage(), 300), System.currentTimeMillis() - t0);
            throw ex;
        } catch (Exception ex) {
            log.warn("cip_pending_fail {} upstream taskId={} type={} msg={} elapsedMs={}",
                    logKey, taskId, ex.getClass().getSimpleName(), truncate(ex.getMessage(), 200),
                    System.currentTimeMillis() - t0);
            throw new IllegalStateException("CIP " + logKey + " 调用失败");
        }
    }

    private String obtainToken() {
        long now = System.currentTimeMillis();
        CachedToken hit = cached.get();
        if (hit != null && hit.expiresAtMs() > now + 30_000L
                && hit.baseUrl().equals(properties.getOaBaseUrl())) {
            return hit.token();
        }
        String url = trimSlash(properties.getOaBaseUrl()) + "/seeyon/rest/token";
        long t0 = System.currentTimeMillis();
        log.info("cip rest/token request userPresent={}",
                properties.getRestUsername() != null && !properties.getRestUsername().isBlank());
        Map<String, String> body = new LinkedHashMap<>();
        body.put("userName", properties.getRestUsername());
        body.put("password", properties.getRestPassword());
        try {
            String raw = client().post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            JsonNode node = objectMapper.readTree(raw == null ? "{}" : raw);
            String tokenId = node.hasNonNull("id") ? node.get("id").asText() : null;
            if (tokenId == null || tokenId.isBlank() || "-1".equals(tokenId)) {
                cached.set(null);
                log.warn("cip_pending_fail rest_token rejected elapsedMs={} body={}",
                        System.currentTimeMillis() - t0, truncate(raw, 200));
                throw new IllegalStateException("CIP REST token 无效");
            }
            cached.set(new CachedToken(properties.getOaBaseUrl(), tokenId, now + 10 * 60_000L));
            log.info("cip rest/token ok elapsedMs={}", System.currentTimeMillis() - t0);
            return tokenId;
        } catch (RestClientResponseException ex) {
            cached.set(null);
            log.warn("cip_pending_fail rest_token http status={} elapsedMs={}",
                    ex.getStatusCode().value(), System.currentTimeMillis() - t0);
            throw new IllegalStateException("CIP REST token HTTP " + ex.getStatusCode().value());
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            cached.set(null);
            log.warn("cip_pending_fail rest_token type={} msg={} elapsedMs={}",
                    ex.getClass().getSimpleName(), truncate(ex.getMessage(), 200),
                    System.currentTimeMillis() - t0);
            throw new IllegalStateException("CIP REST token 调用失败");
        }
    }

    private void assertCipOk(String raw) throws Exception {
        if (raw == null || raw.isBlank()) {
            return;
        }
        JsonNode node = objectMapper.readTree(raw);
        if (node.has("success") && node.get("success").isBoolean() && !node.get("success").asBoolean()) {
            String detail = firstText(node, "message", "errorMessage", "errorMsg", "error_msg", "msg", "error");
            String body = truncate(raw.replaceAll("\\s+", " "), 400);
            throw new IllegalStateException(
                    detail == null || detail.isBlank()
                            ? "CIP 返回 success=false body=" + body
                            : "CIP 返回 success=false: " + truncate(detail, 200) + " body=" + body);
        }
        if (node.hasNonNull("code")) {
            String code = node.get("code").asText();
            if (!"0".equals(code) && !"200".equals(code) && !"true".equalsIgnoreCase(code)) {
                throw new IllegalStateException("CIP 返回 code=" + code);
            }
        }
    }

    private RestClient client() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.getConnectTimeoutMs());
        factory.setReadTimeout(properties.getReadTimeoutMs());
        return RestClient.builder().requestFactory(factory).build();
    }

    private static String trimSlash(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String truncate(String v, int max) {
        if (v == null) {
            return "";
        }
        return v.length() <= max ? v : v.substring(0, max);
    }

    private static boolean hasText(Map<String, Object> payload, String key) {
        if (payload == null || key == null) {
            return false;
        }
        Object v = payload.get(key);
        return v != null && !String.valueOf(v).isBlank();
    }

    private static String firstText(JsonNode node, String... keys) {
        for (String key : keys) {
            if (!node.hasNonNull(key)) {
                continue;
            }
            JsonNode v = node.get(key);
            String text = v.isTextual() || v.isNumber() || v.isBoolean() ? v.asText() : v.toString();
            if (text != null && !text.isBlank() && !"null".equalsIgnoreCase(text)) {
                return text.trim();
            }
        }
        return null;
    }

    private record CachedToken(String baseUrl, String token, long expiresAtMs) {
    }
}
