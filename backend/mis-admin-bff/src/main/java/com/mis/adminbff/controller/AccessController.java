package com.mis.adminbff.controller;

import com.mis.adminbff.dto.AccessView;
import com.mis.adminbff.support.IntranetAccess;
import com.mis.common.core.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 下发当前是否内网与全局 {@code routeAllow}，供壳子路由守卫。 */
@RestController
@RequestMapping("/api/v1/access")
public class AccessController {

    private final IntranetAccess intranetAccess;

    public AccessController(IntranetAccess intranetAccess) {
        this.intranetAccess = intranetAccess;
    }

    @GetMapping
    public Result<AccessView> current(HttpServletRequest request) {
        return Result.ok(new AccessView(intranetAccess.isIntranet(request), intranetAccess.routeAllow()));
    }
}
