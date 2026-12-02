package com.mis.adminbff.dto;

import java.util.List;

/** {@code GET /api/v1/access}：当前区 + 全局前端路由放行。 */
public record AccessView(boolean intranet, List<String> routeAllow) {}
