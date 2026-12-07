package com.mis.taskflow.client;

import com.mis.common.core.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 查 IAM 用户展示名（审批历史 / 待办处理人）。失败返回空，不阻断流程。
 */
@Component
public class IamUserClient {

    private static final Logger log = LoggerFactory.getLogger(IamUserClient.class);

    private final RestClient client;

    public IamUserClient(
            RestClient.Builder builder,
            @Value("${mis.taskflow.iam.base-url:http://localhost:8102}") String iamBaseUrl) {
        this.client = builder.baseUrl(iamBaseUrl).build();
    }

    public String findDisplayName(Long tenantId, Long userId) {
        if (tenantId == null || userId == null) {
            return null;
        }
        return findDisplayNames(tenantId, List.of(userId)).get(userId);
    }

    public Map<Long, String> findDisplayNames(Long tenantId, Collection<Long> userIds) {
        Map<Long, String> out = new LinkedHashMap<>();
        if (tenantId == null || userIds == null || userIds.isEmpty()) {
            return out;
        }
        List<Long> ids = userIds.stream().filter(id -> id != null).distinct().toList();
        if (ids.isEmpty()) {
            return out;
        }
        try {
            Result<List<UserBrief>> result = client.post()
                    .uri("/internal/v1/users/briefs")
                    .body(Map.of("tenantId", tenantId, "ids", ids))
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            if (result == null || result.getCode() != 0 || result.getData() == null) {
                log.warn("iam_user_briefs fail tenantId={} size={} code={}",
                        tenantId, ids.size(), result == null ? null : result.getCode());
                return out;
            }
            for (UserBrief brief : result.getData()) {
                if (brief == null || brief.id() == null) {
                    continue;
                }
                String name = displayOf(brief);
                if (StringUtils.hasText(name)) {
                    out.put(brief.id(), name.trim());
                }
            }
            log.info("iam_user_briefs ok tenantId={} requested={} resolved={}",
                    tenantId, ids.size(), out.size());
            return out;
        } catch (Exception ex) {
            log.warn("iam_user_briefs unexpected tenantId={} type={} msg={}",
                    tenantId, ex.getClass().getSimpleName(), ex.getMessage());
            return out;
        }
    }

    private static String displayOf(UserBrief brief) {
        if (StringUtils.hasText(brief.realName())) {
            return brief.realName();
        }
        return brief.username();
    }

    public record UserBrief(Long id, String username, String realName) {
    }
}
