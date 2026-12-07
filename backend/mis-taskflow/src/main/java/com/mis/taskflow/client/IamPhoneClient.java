package com.mis.taskflow.client;

import com.mis.common.core.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 取 IAM 用户手机号，供 CIP {@code noneBindingReceiver}。失败返回 null，不阻断审批。
 */
@Component
public class IamPhoneClient {

    private static final Logger log = LoggerFactory.getLogger(IamPhoneClient.class);

    private final RestClient client;

    public IamPhoneClient(
            RestClient.Builder builder,
            @Value("${mis.taskflow.iam.base-url:http://localhost:8102}") String iamBaseUrl) {
        this.client = builder.baseUrl(iamBaseUrl).build();
    }

    public String findPhone(Long userId) {
        if (userId == null) {
            return null;
        }
        try {
            Result<String> result = client.get()
                    .uri("/internal/v1/users/{id}/phone", userId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            if (result == null || result.getCode() != 0) {
                log.warn("iam_phone fail userId={} code={} msg={}",
                        userId,
                        result == null ? null : result.getCode(),
                        result == null ? "no_response" : result.getMessage());
                return null;
            }
            String phone = result.getData();
            boolean present = phone != null && !phone.isBlank();
            log.info("iam_phone ok userId={} phonePresent={}", userId, present);
            return present ? phone.trim() : null;
        } catch (Exception ex) {
            log.warn("cip_pending_skip_no_phone iam_phone_failed userId={} type={} msg={}",
                    userId, ex.getClass().getSimpleName(), ex.getMessage());
            return null;
        }
    }
}
