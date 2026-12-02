package com.mis.adminbff.dto;

import java.util.List;

public record AppView(
        String id,
        String tenantId,
        String code,
        String name,
        String icon,
        String basePath,
        String description,
        String portalGroup,
        String kind,
        String runtime,
        Integer sort,
        Integer status,
        boolean enterable,
        /** 该应用声明仅内网；有菜单授权时仍展示卡片，非内网客户端 enterable=false。 */
        boolean intranetOnly,
        /** micro-app / iframe 子应用入口 HTML 地址（sys_app.mfe_remote） */
        String entry,
        /** 该 APP 前端路由前缀（BFF {@code mis.access} 下发，供守卫匹配） */
        List<String> routePrefixes
) {}
