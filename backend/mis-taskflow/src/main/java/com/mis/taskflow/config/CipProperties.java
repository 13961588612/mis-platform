package com.mis.taskflow.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 致远 CIP 待办推送（{@code mis.cip}）。默认关闭，配齐 OA 后再开。
 *
 * <p>权威：{@code docs/integration/cip-pending-penetration.md}。
 */
@ConfigurationProperties(prefix = "mis.cip")
public class CipProperties {

    private boolean enabled = false;
    /** 与 CIP 应用编码完全一致。 */
    private String registerCode = "";
    /** 业务服务器调 receive 的 OA 内网根地址。 */
    private String oaBaseUrl = "";
    /** 打开页前缀，如 {@code http://10.254.26.34/mis}。 */
    private String misWeb = "";
    private String restUsername = "";
    private String restPassword = "";
    private int connectTimeoutMs = 5_000;
    private int readTimeoutMs = 15_000;
    /** 补传宽限秒数：刚创建的待办不立刻判缺口。 */
    private int backfillGraceSeconds = 60;
    private int backfillBatchSize = 50;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getRegisterCode() {
        return registerCode;
    }

    public void setRegisterCode(String registerCode) {
        this.registerCode = registerCode != null ? registerCode.trim() : "";
    }

    public String getOaBaseUrl() {
        return oaBaseUrl;
    }

    public void setOaBaseUrl(String oaBaseUrl) {
        this.oaBaseUrl = oaBaseUrl != null ? oaBaseUrl.trim() : "";
    }

    public String getMisWeb() {
        return misWeb;
    }

    public void setMisWeb(String misWeb) {
        this.misWeb = misWeb != null ? misWeb.trim() : "";
    }

    public String getRestUsername() {
        return restUsername;
    }

    public void setRestUsername(String restUsername) {
        this.restUsername = restUsername != null ? restUsername : "";
    }

    public void setRestPassword(String restPassword) {
        this.restPassword = restPassword != null ? restPassword : "";
    }

    public String getRestPassword() {
        return restPassword;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs > 0 ? connectTimeoutMs : 5_000;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs > 0 ? readTimeoutMs : 15_000;
    }

    public int getBackfillGraceSeconds() {
        return backfillGraceSeconds;
    }

    public void setBackfillGraceSeconds(int backfillGraceSeconds) {
        this.backfillGraceSeconds = Math.max(backfillGraceSeconds, 0);
    }

    public int getBackfillBatchSize() {
        return backfillBatchSize;
    }

    public void setBackfillBatchSize(int backfillBatchSize) {
        this.backfillBatchSize = backfillBatchSize > 0 ? backfillBatchSize : 50;
    }

    public boolean isReady() {
        return enabled
                && !registerCode.isBlank()
                && !oaBaseUrl.isBlank()
                && !misWeb.isBlank()
                && !restUsername.isBlank()
                && !restPassword.isBlank();
    }
}
