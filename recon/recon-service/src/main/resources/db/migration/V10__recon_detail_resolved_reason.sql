-- 差异关闭原因：区分「正常配平」与「证据行失效自动关闭」
--   null              : 正常配平出池
--   anchor_excluded   : 锚点行被数据源行过滤（fetch_config_json.row_filter）排除，证据不再成立
--   anchor_missing    : 锚点行已不在台账（删除/重建清理）
ALTER TABLE recon_detail ADD COLUMN IF NOT EXISTS resolved_reason VARCHAR(64);

COMMENT ON COLUMN recon_detail.resolved_reason IS '关闭原因：NULL=正常配平；anchor_excluded=锚点行被行过滤排除；anchor_missing=锚点行不在台账';
