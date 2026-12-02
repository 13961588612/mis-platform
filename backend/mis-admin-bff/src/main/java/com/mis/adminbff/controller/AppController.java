package com.mis.adminbff.controller;

import com.mis.adminbff.client.IamWebClient;
import com.mis.adminbff.client.SystemWebClient;
import com.mis.adminbff.client.model.AppVO;
import com.mis.adminbff.dto.AppUpdateRequest;
import com.mis.adminbff.dto.AppView;
import com.mis.adminbff.support.IntranetAccess;
import com.mis.adminbff.support.RequestContext;
import com.mis.common.core.exception.BusinessException;
import com.mis.common.core.exception.ResultCode;
import com.mis.common.core.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/apps")
public class AppController {

    /**
     * 本仓已实现、可进入的 host 子系统 code。
     *
     * <p>仅内网 APP 另由 {@link IntranetAccess} 在非内网 Host 上将 {@code enterable} 置 false。
     */
    private static final Set<String> ENTERABLE_CODES = Set.of("system", "kb", "agent", "iqd", "finance");

    private final IamWebClient iamWebClient;
    private final SystemWebClient systemWebClient;
    private final IntranetAccess intranetAccess;

    public AppController(
            IamWebClient iamWebClient,
            SystemWebClient systemWebClient,
            IntranetAccess intranetAccess) {
        this.iamWebClient = iamWebClient;
        this.systemWebClient = systemWebClient;
        this.intranetAccess = intranetAccess;
    }

    @GetMapping
    public Result<List<AppView>> list(HttpServletRequest request) {
        Long tenantId = RequestContext.requireTenantId();
        Long userId = RequestContext.requireLoginUser().getUserId();
        if (userId == null) {
            throw new BusinessException(ResultCode.UNAUTHORIZED);
        }
        List<AppVO> apps = iamWebClient.listApps(tenantId, "subsystem");
        List<Long> menuIds = iamWebClient.listUserMenuIds(userId);
        Set<Long> accessibleAppIds = new HashSet<>(systemWebClient.accessibleAppIds(menuIds));
        boolean intranet = intranetAccess.isIntranet(request);
        List<AppView> views = apps.stream()
                .filter((app) -> accessibleAppIds.contains(parseAppId(app.id())))
                .map((app) -> toView(app, intranet))
                .toList();
        return Result.ok(views);
    }

    private static Long parseAppId(String id) {
        if (id == null || id.isBlank()) {
            return -1L;
        }
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException ex) {
            return -1L;
        }
    }

    @PutMapping("/{id}")
    public Result<AppView> update(@PathVariable Long id, @RequestBody AppUpdateRequest request, HttpServletRequest http) {
        AppVO updated = iamWebClient.updateApp(id, request);
        boolean intranet = intranetAccess.isIntranet(http);
        return Result.ok(toView(updated, intranet));
    }

    private AppView toView(AppVO app, boolean intranet) {
        String runtime = app.runtime() != null ? app.runtime() : "host";
        boolean intranetOnly = intranetAccess.isIntranetOnly(app.code());
        boolean enterable = (app.status() == null || app.status() == 1) && (
                "remote".equalsIgnoreCase(runtime) || "iframe".equalsIgnoreCase(runtime)
                        || ("host".equalsIgnoreCase(runtime) && ENTERABLE_CODES.contains(app.code())));
        if (intranetOnly && !intranet) {
            enterable = false;
        }
        return new AppView(
                app.id(),
                app.tenantId(),
                app.code(),
                app.name(),
                app.icon(),
                app.basePath(),
                app.description(),
                app.portalGroup(),
                app.kind(),
                app.runtime(),
                app.sort(),
                app.status(),
                enterable,
                intranetOnly,
                app.mfeRemote(),
                intranetAccess.routePrefixesFor(app.code(), runtime, app.basePath()));
    }
}
