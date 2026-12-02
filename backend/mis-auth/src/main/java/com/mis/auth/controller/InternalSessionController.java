package com.mis.auth.controller;

import com.mis.auth.dto.LoginResponse;
import com.mis.auth.dto.SessionByUserRequest;
import com.mis.auth.service.AuthService;
import com.mis.auth.support.AuthCookieSupport;
import com.mis.common.core.result.Result;
import jakarta.servlet.http.HttpServletRequest;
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
        AuthService.LoginResult result = authService.issueSessionByUser(
                request.userId(),
                request.appCode(),
                AuthCookieSupport.clientInfo(httpRequest),
                source);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE,
                        cookieSupport.refreshCookie(result.appCode(), result.refreshToken(), httpRequest)
                                .toString())
                .body(Result.ok(result.response()));
    }
}
