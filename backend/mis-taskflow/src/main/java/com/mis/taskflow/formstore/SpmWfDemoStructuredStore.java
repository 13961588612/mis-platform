package com.mis.taskflow.formstore;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mis.common.core.exception.BusinessException;
import com.mis.common.core.exception.ResultCode;
import com.mis.taskflow.domain.entity.BizFormSpmWfDemo;
import com.mis.taskflow.domain.repository.BizFormSpmWfDemoRepository;
import com.mis.taskflow.support.IdGenerator;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code SPM_WF_DEMO} → {@code biz_form_spm_wf_demo}（ADR-023 试点）。
 */
@Component
public class SpmWfDemoStructuredStore implements FormStructuredStore {

    public static final String FORM_CODE = "SPM_WF_DEMO";
    public static final String TABLE = "biz_form_spm_wf_demo";

    private static final TypeReference<List<Map<String, Object>>> LIST_OF_MAP =
            new TypeReference<>() {};

    /** 演示附件 data URL 单条上限；超限只保留元数据，避免 form_record 响应撑爆 BFF 默认缓冲。 */
    private static final int MAX_ATTACHMENT_URL_CHARS = 48 * 1024;

    private final BizFormSpmWfDemoRepository repository;
    private final ObjectMapper objectMapper;

    public SpmWfDemoStructuredStore(BizFormSpmWfDemoRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Override
    public String formCode() {
        return FORM_CODE;
    }

    @Override
    public String storageTable() {
        return TABLE;
    }

    @Override
    public Long save(Long tenantId, Long operatorId, Map<String, Object> values) {
        LocalDateTime now = LocalDateTime.now();
        BizFormSpmWfDemo row = new BizFormSpmWfDemo();
        row.setId(IdGenerator.nextId());
        row.setTenantId(tenantId);
        row.setCreatedBy(operatorId);
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        row.setDeleted(0);
        applyValues(row, values);
        repository.save(row);
        return row.getId();
    }

    @Override
    public void update(Long tenantId, Long dataId, Map<String, Object> values) {
        BizFormSpmWfDemo row = require(tenantId, dataId);
        applyValues(row, values);
        row.setUpdatedAt(LocalDateTime.now());
        repository.save(row);
    }

    @Override
    public Map<String, Object> load(Long tenantId, Long dataId) {
        return toMap(require(tenantId, dataId));
    }

    @Override
    public String toSnapshot(Long tenantId, Long dataId) {
        try {
            return objectMapper.writeValueAsString(load(tenantId, dataId));
        } catch (JsonProcessingException e) {
            throw new BusinessException(ResultCode.INTERNAL_ERROR, "序列化表单快照失败");
        }
    }

    @Override
    public void bindFormRecord(Long tenantId, Long dataId, Long formRecordId) {
        BizFormSpmWfDemo row = require(tenantId, dataId);
        row.setFormRecordId(formRecordId);
        row.setUpdatedAt(LocalDateTime.now());
        repository.save(row);
    }

    private BizFormSpmWfDemo require(Long tenantId, Long dataId) {
        return repository.findByIdAndTenantIdAndDeleted(dataId, tenantId, 0)
                .orElseThrow(() -> new BusinessException(ResultCode.NOT_FOUND, "演示表单数据不存在"));
    }

    private void applyValues(BizFormSpmWfDemo row, Map<String, Object> values) {
        if (values == null) {
            return;
        }
        if (values.containsKey("title")) {
            row.setTitle(asString(values.get("title")));
        }
        if (values.containsKey("remark")) {
            row.setRemark(asString(values.get("remark")));
        }
        if (values.containsKey("items")) {
            row.setItems(asJson(values.get("items"), "items"));
        }
        if (values.containsKey("attachments")) {
            row.setAttachments(asJson(sanitizeAttachments(values.get("attachments")), "attachments"));
        }
    }

    /**
     * 演示用附件可含 data URL；过长则清空 url，保留 id/name/size，避免宽表与快照过大。
     */
    private Object sanitizeAttachments(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return raw;
        }
        List<Map<String, Object>> out = new java.util.ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> m)) {
                continue;
            }
            Map<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                copy.put(String.valueOf(e.getKey()), e.getValue());
            }
            Object url = copy.get("url");
            if (url != null && String.valueOf(url).length() > MAX_ATTACHMENT_URL_CHARS) {
                copy.put("url", "");
                copy.put("urlOmitted", true);
            }
            out.add(copy);
        }
        return out;
    }

    private Map<String, Object> toMap(BizFormSpmWfDemo row) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (row.getTitle() != null) {
            m.put("title", row.getTitle());
        }
        if (row.getRemark() != null) {
            m.put("remark", row.getRemark());
        }
        m.put("items", readList(row.getItems()));
        m.put("attachments", readList(row.getAttachments()));
        return m;
    }

    private List<Map<String, Object>> readList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, LIST_OF_MAP);
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private static String asString(Object v) {
        if (v == null) {
            return null;
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    private String asJson(Object v, String field) {
        if (v == null) {
            return null;
        }
        try {
            if (v instanceof String s) {
                return s.isBlank() ? null : s;
            }
            return objectMapper.writeValueAsString(v);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ResultCode.VALIDATION_ERROR, field + " 格式无效");
        }
    }
}
