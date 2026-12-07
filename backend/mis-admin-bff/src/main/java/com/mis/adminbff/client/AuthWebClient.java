package com.mis.adminbff.client;

import com.mis.adminbff.config.BffProperties;
import com.mis.adminbff.dto.embed.TicketLoginCall;
import com.mis.adminbff.dto.embed.TicketLoginResponse;
import com.mis.adminbff.support.RequestContext;
import com.mis.common.core.exception.BusinessException;
import com.mis.common.core.exception.ResultCode;
import com.mis.common.core.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class AuthWebClient extends AbstractDownstreamClient {

    private static final Logger log = LoggerFactory.getLogger(AuthWebClient.class);

    private static final String SESSION_BY_USER = "/internal/v1/auth/session-by-user";

    private static final ParameterizedTypeReference<Result<Map<String, Long>>> COUNT =
            new ParameterizedTypeReference<>() {};

    private static final ParameterizedTypeReference<Result<TicketLoginResponse>> LOGIN =
            new ParameterizedTypeReference<>() {};

    public AuthWebClient(
            @Qualifier("plainWebClientBuilder") WebClient.Builder plainBuilder,
            @Qualifier("loadBalancedWebClientBuilder") WebClient.Builder loadBalancedBuilder,
            BffProperties properties) {
        super(buildClient(plainBuilder, loadBalancedBuilder, properties), properties.getAggregateTimeoutMs());
    }

    private static WebClient buildClient(
            WebClient.Builder plainBuilder,
            WebClient.Builder loadBalancedBuilder,
            BffProperties properties) {
        WebClient.Builder builder = properties.isAuthDiscoveryEnabled() ? loadBalancedBuilder : plainBuilder;
        return builder.baseUrl(resolveBaseUrl(
                properties.isAuthDiscoveryEnabled(),
                properties.getAuthServiceId(),
                properties.getAuthBaseUrl())).build();
    }

    public long onlineUserCount(Long appId) {
        Map<String, Long> data = block(client().get()
                .uri(queryUri("/internal/v1/stats/online-users", "appId", appId))
                .retrieve()
                .bodyToMono(COUNT));
        return data != null && data.get("count") != null ? data.get("count") : 0L;
    }

    /**
     * 调用 mis-auth 内部签发会话，并把 Set-Cookie 原样带回浏览器。
     */
    public IssuedSession issueSession(long userId, String appCode, String source, TicketLoginCall call) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", userId);
        body.put("appCode", appCode);
        body.put("source", source);
        log.info("auth session-by-user request: userId={}, appCode={}", userId, appCode);
        try {
            ResponseEntity<Result<TicketLoginResponse>> entity = client().post()
                    .uri(SESSION_BY_USER)
                    .headers(headers -> {
                        if (call != null) {
                            if (call.forwardedPrefix() != null && !call.forwardedPrefix().isBlank()) {
                                headers.set("X-Forwarded-Prefix", call.forwardedPrefix().trim());
                            }
                            if (call.forwardedFor() != null && !call.forwardedFor().isBlank()) {
                                headers.set("X-Forwarded-For", call.forwardedFor().trim());
                            }
                            if (call.userAgent() != null && !call.userAgent().isBlank()) {
                                headers.set(HttpHeaders.USER_AGENT, call.userAgent().trim());
                            }
                        }
                    })
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(body)
                    .retrieve()
                    .toEntity(LOGIN)
                    .block(timeout());
            if (entity == null) {
                throw new BusinessException(ResultCode.INTERNAL_ERROR, "签发会话无响应");
            }
            TicketLoginResponse data = RequestContext.unwrap(entity.getBody());
            List<String> cookies = entity.getHeaders().get(HttpHeaders.SET_COOKIE);
            String setCookie = cookies == null || cookies.isEmpty() ? null : cookies.get(0);
            log.info("auth session-by-user ok: userId={}, hasSetCookie={}",
                    userId, setCookie != null && !setCookie.isBlank());
            return new IssuedSession(data, setCookie);
        } catch (BusinessException ex) {
            log.warn("auth session-by-user fail: userId={}, code={}, msg={}",
                    userId, ex.getCode(), ex.getMessage());
            throw ex;
        } catch (WebClientResponseException ex) {
            String raw = ex.getResponseBodyAsString();
            log.warn("auth session-by-user http fail: userId={}, path={}, status={}, body={}",
                    userId, SESSION_BY_USER, ex.getStatusCode().value(), truncateBody(raw));
            throw downstreamFailure(ex, "mis-auth", "POST " + SESSION_BY_USER);
        } catch (Exception ex) {
            log.warn("auth session-by-user unexpected: userId={}, type={}, msg={}",
                    userId, ex.getClass().getSimpleName(), ex.getMessage());
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "签发会话失败: " + ex.getMessage());
        }
    }

    private static String truncateBody(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String compact = raw.replaceAll("\\s+", " ").trim();
        return compact.length() <= 300 ? compact : compact.substring(0, 300);
    }

    public record IssuedSession(TicketLoginResponse login, String setCookie) {
    }
}
