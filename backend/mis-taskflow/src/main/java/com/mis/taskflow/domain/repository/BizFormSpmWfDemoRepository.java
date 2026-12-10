package com.mis.taskflow.domain.repository;

import com.mis.taskflow.domain.entity.BizFormSpmWfDemo;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BizFormSpmWfDemoRepository extends JpaRepository<BizFormSpmWfDemo, Long> {

    Optional<BizFormSpmWfDemo> findByIdAndTenantIdAndDeleted(Long id, Long tenantId, Integer deleted);
}
