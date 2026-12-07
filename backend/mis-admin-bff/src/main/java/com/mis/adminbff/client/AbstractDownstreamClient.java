package com.mis.adminbff.client;

import com.mis.adminbff.config.BffProperties;
import com.mis.adminbff.support.RequestContext;
import com.mis.common.core.constant.SecurityConstants;
import com.mis.common.core.exception.BusinessException;
import com.mis.common.core.exception.ResultCode;
import com.mis.common.core.result.Result;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.util.UriBuilder;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

public abstract class AbstractDownstreamClient {

    private final WebClient webClient;
    private final Duration timeout;

    protected AbstractDownstreamClient(WebClient webClient, long timeoutMs) {
        this.webClient = webClient;
        this.timeout = Duration.ofMillis(Math.max(timeoutMs, 500));
    }

    protected WebClient client() {
        return webClient;
    }

    protected Duration timeout() {
        return timeout;
    }

    protected Consumer<org.springframework.http.HttpHeaders> operatorHeaders(Long operatorUserId) {
        return headers -> {
            if (operatorUserId != null) {
                headers.set(SecurityConstants.HEADER_USER_ID, String.valueOf(operatorUserId));
            }
        };
    }

    /** 透传 Gateway 上下文，供下游 DataScope / 操作人校验。 */
    protected Consumer<org.springframework.http.HttpHeaders> loginContextHeaders() {
        return loginContextHeadersStatic();
    }

    /**
     * 静态版登录上下文头（供 BFF 侧非客户端组件如 ReconProxyController 复用）。
     *
     * <p>语义与 {@link #loginContextHeaders()} 完全一致：从
     * {@link com.mis.common.security.context.SecurityContextHolder} 取当前
     * {@link LoginUser}，把 X-User-Id / X-Tenant-Id / X-App-Id / X-Employee-Id
     * / X-Username 逐一带上；无安全上下文则不带任何头（白名单或未认证调用）。
     */
    public static Consumer<org.springframework.http.HttpHeaders> loginContextHeadersStatic() {
        return headers -> {
            try {
                var user = com.mis.common.security.context.SecurityContextHolder.getOptional().orElse(null);
                if (user == null) {
                    return;
                }
                if (user.getUserId() != null) {
                    headers.set(SecurityConstants.HEADER_USER_ID, String.valueOf(user.getUserId()));
                }
                if (user.getTenantId() != null) {
                    headers.set(SecurityConstants.HEADER_TENANT_ID, String.valueOf(user.getTenantId()));
                }
                if (user.getAppId() != null) {
                    headers.set(SecurityConstants.HEADER_APP_ID, String.valueOf(user.getAppId()));
                }
                if (user.getEmployeeId() != null) {
                    headers.set(SecurityConstants.HEADER_EMPLOYEE_ID, String.valueOf(user.getEmployeeId()));
                }
                if (user.getUsername() != null) {
                    headers.set(SecurityConstants.HEADER_USERNAME, user.getUsername());
                }
            } catch (Exception ignored) {
                // 无安全上下文时不透传
            }
        };
    }

    protected <T> T block(Mono<Result<T>> mono) {
        return block(mono, timeout);
    }

    /**
     * 带自定义超时的阻塞调用（MDL build / self-heal 等长操作需大于默认 chat 超时）。
     */
    protected <T> T block(Mono<Result<T>> mono, Duration overrideTimeout) {
        Duration effective = overrideTimeout == null ? timeout : overrideTimeout;
        try {
            Result<T> result = mono.block(effective);
            return RequestContext.unwrap(result);
        } catch (BusinessException ex) {
            throw ex;
        } catch (WebClientResponseException ex) {
            throw downstreamFailure(ex);
        } catch (Exception ex) {
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "下游调用失败: " + ex.getMessage());
        }
    }

    /**
     * 把下游（mis-iqd / ai-platform）的 HTTP 错误尽量透出可读原因。
     *
     * <p>此前统一吞成「下游调用失败: HTTP 500」，用户在界面上看不到真实原因
     * （例如 ai-platform 的「连接 X 的 MDL 尚未构建」），无法自救。
     *
     * <p>下游错误体多为 code/message 信封（HTTP 500 时 WebClient 在反序列化前
     * 即抛 WebClientResponseException）；这里手工解析该体，命中则以**下游 code + message**
     * 抛出（保留可诊断信息），否则回退到通用文案。
     */
    protected BusinessException downstreamFailure(WebClientResponseException ex) {
        int status = ex.getStatusCode().value();
        String raw = ex.getResponseBodyAsString();
        if (raw != null && !raw.isBlank()) {
            try {
                com.fasterxml.jackson.databind.JsonNode node =
                        new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
                String message = node.path("message").asText("");
                int code = node.path("code").asInt(0);
                if (message != null && !message.isBlank()) {
                    int outCode = code != 0 ? code : ResultCode.INTERNAL_ERROR.getCode();
                    return new BusinessException(outCode,
                            "下游调用失败: " + message + "（HTTP " + status + "）");
                }
            } catch (Exception ignore) {
                // 回退通用文案
            }
        }
        return new BusinessException(ResultCode.INTERNAL_ERROR,
                "下游调用失败: HTTP " + status);
    }

    /** 带下游服务名与接口路径，便于日志和页面定位。 */
    protected BusinessException downstreamFailure(WebClientResponseException ex, String downstream, String api) {
        BusinessException base = downstreamFailure(ex);
        String where = (downstream == null || downstream.isBlank() ? "downstream" : downstream.trim())
                + (api == null || api.isBlank() ? "" : " " + api.trim());
        String message = base.getMessage() == null ? "" : base.getMessage();
        if (message.contains("（HTTP ")) {
            message = message.replace("（HTTP ", "（" + where + " HTTP ");
        } else {
            message = message + "（" + where + "）";
        }
        return new BusinessException(base.getCode(), message);
    }

    /** 拉取非 Result 包装的原始字节（如图片代理）。 */
    protected byte[] blockBytes(Mono<byte[]> mono) {
        try {
            byte[] body = mono.block(timeout);
            if (body == null) {
                throw new BusinessException(ResultCode.INTERNAL_ERROR, "下游无响应");
            }
            return body;
        } catch (BusinessException ex) {
            throw ex;
        } catch (WebClientResponseException ex) {
            throw downstreamFailure(ex);
        } catch (Exception ex) {
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "下游调用失败: " + ex.getMessage());
        }
    }

    protected void blockVoid(Mono<Result<Void>> mono) {
        block(mono);
    }

    protected <T> Mono<Result<T>> get(String uri, Object... uriVariables) {
        return webClient.get()
                .uri(uri, uriVariables)
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Result<T>>() {});
    }

    protected <T> Mono<Result<T>> get(ParameterizedTypeReference<Result<T>> type, String uri, Object... uriVariables) {
        return webClient.get()
                .uri(uri, uriVariables)
                .retrieve()
                .bodyToMono(type);
    }

    protected <T> Mono<Result<T>> post(Object body, ParameterizedTypeReference<Result<T>> type, String uri) {
        return webClient.post()
                .uri(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .retrieve()
                .bodyToMono(type);
    }

    protected <T> Mono<Result<T>> put(Object body, ParameterizedTypeReference<Result<T>> type, String uri, Object... uriVariables) {
        return webClient.put()
                .uri(uri, uriVariables)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .retrieve()
                .bodyToMono(type);
    }

    protected <T> Mono<Result<T>> put(
            Object body,
            ParameterizedTypeReference<Result<T>> type,
            Consumer<org.springframework.http.HttpHeaders> headers,
            String uri,
            Object... uriVariables) {
        return webClient.put()
                .uri(uri, uriVariables)
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .retrieve()
                .bodyToMono(type);
    }

    protected Mono<Result<Void>> delete(
            Consumer<org.springframework.http.HttpHeaders> headers,
            String uri,
            Object... uriVariables) {
        return webClient.delete()
                .uri(uri, uriVariables)
                .headers(headers)
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Result<Void>>() {});
    }

    protected Mono<Result<Void>> delete(String uri, Object... uriVariables) {
        return webClient.delete()
                .uri(uri, uriVariables)
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Result<Void>>() {});
    }

    /**
     * 统一的带查询串 GET URI 构造（T3 收口，DEF-01/DEF-02/C-1 范式统一）。
     *
     * <p>返回一个作用在 WebClient 自身 {@link UriBuilder}（由携带 baseUrl 的
     * {@code DefaultUriBuilderFactory} 产出）上的函数，交给 {@code uri(Function)}
     * 重载：<b>编码只发生一次，且 baseUrl 的 scheme/host/port 不会丢</b>（服务发现
     * 依赖的 host=服务名也保留）。这是 {@code KbWebClient.buildUri()} /
     * {@code IamWebClient.pageUsers()} 已验证的 DEF 修复范式，本方法把同一套语义
     * 收口到基类，供各下游客户端把剩余「巧合安全」的 {@code .build(true).toUriString()}
     * 调用点替换掉。
     *
     * <p>参数以 {@code name, value, name, value, ...} 交替传入；{@code null} 与
     * 空白值一律跳过（「没传」≠「传了空值」，与旧实现 {@code queryParamIfPresent}
     * /空白过滤语义一致）。非空值以 {@code {pN}} 占位 + {@code build(Map)} 展开：
     * 值里的 {@code &}、{@code =}、花括号都被当成纯数据整体编码，既防查询串注入，
     * 也不会被误解析成 URI 模板变量。
     *
     * <p><b>不要「简化」成返回 {@link URI}</b>：{@code uri(URI)} 不经过
     * {@code uriBuilderFactory}，相对路径会丢掉 baseUrl——比双重编码更难查。
     *
     * @param path          路径（相对 baseUrl）
     * @param nameValuePairs 查询参数名值对（{@code name1, value1, name2, value2, ...}）
     * @return 供 {@code WebClient.uri(Function)} 消费的 URI 构造函数
     */
    protected static Function<UriBuilder, URI> queryUri(String path, Object... nameValuePairs) {
        return uriBuilder -> {
            uriBuilder.path(path);
            Map<String, Object> uriVariables = new LinkedHashMap<>();
            if (nameValuePairs != null) {
                for (int i = 0; i + 1 < nameValuePairs.length; i += 2) {
                    String name = String.valueOf(nameValuePairs[i]);
                    Object value = nameValuePairs[i + 1];
                    if (value == null) {
                        continue;
                    }
                    String text = String.valueOf(value);
                    if (text.isBlank()) {
                        continue;
                    }
                    String variableName = "p" + uriVariables.size();
                    uriBuilder.queryParam(name, "{" + variableName + "}");
                    uriVariables.put(variableName, text);
                }
            }
            return uriBuilder.build(uriVariables);
        };
    }

    protected static String resolveBaseUrl(boolean discovery, String serviceId, String baseUrl) {
        if (discovery) {
            return "http://" + serviceId;
        }
        return baseUrl;
    }
}
