package com.mis.auth.controller;

import com.mis.auth.dto.LoginResponse;
import com.mis.auth.dto.SessionByUserRequest;
import com.mis.auth.service.AuthService;
import com.mis.auth.support.AuthCookieSupport;
import com.mis.common.core.exception.BusinessException;
import com.mis.common.core.exception.ResultCode;
import com.mis.common.core.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部签发管理台会话（BFF ticket-login 等）。不挂 {@code /api/v1}，避免口令登录绕过。
 */
@RestController
@RequestMapping("/internal/v1/auth")
public class InternalSessionController {

    private static final Logger log = LoggerFactory.getLogger(InternalSessionController.class);

    private final AuthService authService;
    private final AuthCookieSupport cookieSupport;

    public InternalSessionController(AuthService authService, AuthCookieSupport cookieSupport) {
        this.authService = authService;
        this.cookieSupport = cookieSupport;
    }

    /**
     * 按 userId 签发 Access Token + Refresh Cookie，语义对齐密码登录成功后半段。
     */
    @PostMapping("/session-by-user")
    public ResponseEntity<Result<LoginResponse>> sessionByUser(
            @Valid @RequestBody SessionByUserRequest request,
            HttpServletRequest httpRequest) {
        String source = request.source() == null || request.source().isBlank()
                ? "内部签发会话"
                : request.source().trim();
        log.info("auth session-by-user: userId={}, appCode={}, source={}",
                request.userId(), request.appCode(), source);
        try {
            AuthService.LoginResult result = authService.issueSessionByUser(
                    request.userId(),
                    request.appCode(),
                    AuthCookieSupport.clientInfo(httpRequest),
                    source);
            log.info("auth session-by-user ok: userId={}, appCode={}",
                    request.userId(), request.appCode());
            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE,
                            cookieSupport.refreshCookie(result.appCode(), result.refreshToken(), httpRequest)
                                    .toString())
                    .body(Result.ok(result.response()));
        } catch (BusinessException ex) {
            log.warn("auth session-by-user fail: userId={}, appCode={}, code={}, msg={}",
                    request.userId(), request.appCode(), ex.getCode(), ex.getMessage());
            throw ex;
        } catch (Exception ex) {
            log.error("auth session-by-user unexpected: userId={}, appCode={}, type={}, msg={}",
                    request.userId(), request.appCode(), ex.getClass().getSimpleName(), ex.getMessage());
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "签发会话失败: " + ex.getMessage());
        }
    }
}
