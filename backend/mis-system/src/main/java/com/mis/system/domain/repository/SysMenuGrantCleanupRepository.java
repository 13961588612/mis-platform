package com.mis.system.domain.repository;

import com.mis.system.domain.entity.SysMenu;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;

/**
 * 菜单硬删时清理 {@code sys_role_permission}（与 IAM 同库，ADR-001）。
 * 仅用于级联删除，不承载角色授权业务。
 */
public interface SysMenuGrantCleanupRepository extends JpaRepository<SysMenu, Long> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            DELETE FROM sys_role_permission
            WHERE perm_type = 'menu'::sys_perm_type
              AND target_id IN (:menuIds)
            """, nativeQuery = true)
    int deleteRoleMenuGrants(@Param("menuIds") Collection<Long> menuIds);
}
