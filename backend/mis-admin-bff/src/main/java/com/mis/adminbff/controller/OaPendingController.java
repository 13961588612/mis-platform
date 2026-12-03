package com.mis.adminbff.controller;

import com.mis.adminbff.dto.embed.TicketLoginCall;
import com.mis.adminbff.dto.oa.OaPendingLoginRequest;
import com.mis.adminbff.dto.oa.OaPendingLoginResponse;
import com.mis.adminbff.service.OaPendingService;
import com.mis.common.core.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CIP 待办穿透登录（无 MIS JWT；Gateway 白名单 + 拦截器豁免）。
 */
@RestController
@RequestMapping("/api/v1/oa/pending")
public class OaPendingController {

    private static final Logger log = LoggerFactory.getLogger(OaPendingController.class);

    private final OaPendingService oaPendingService;

    public OaPendingController(OaPendingService oaPendingService) {
        this.oaPendingService = oaPendingService;
    }

    @PostMapping("/login")
    public ResponseEntity<Result<OaPendingLoginResponse>> login(
            @Valid @RequestBody OaPendingLoginRequest request,
            HttpServletRequest httpRequest) {
        log.info("oa pending-login http: hostId={}, taskId={}",
                request.hostId(), request.taskId());
        OaPendingService.PendingOutcome outcome = oaPendingService.login(
                request,
                new TicketLoginCall(
                        httpRequest.getHeader("X-Forwarded-Prefix"),
                        httpRequest.getHeader("X-Forwarded-For"),
                        httpRequest.getHeader(HttpHeaders.USER_AGENT)));
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok();
        if (outcome.session().setCookie() != null && !outcome.session().setCookie().isBlank()) {
            builder.header(HttpHeaders.SET_COOKIE, outcome.session().setCookie());
        }
        return builder.body(Result.ok(outcome.body()));
    }
}
