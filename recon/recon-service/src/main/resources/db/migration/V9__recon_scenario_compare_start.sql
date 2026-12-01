-- 对账起始边界：早于该时刻（按台账 record_time 判断）的数据不参与单边差异判定。
-- 背景：数据源首次拉取默认回看 24 小时，若两侧数据源配置时间不同，早期区段必然只有一侧有数据，
--       会产生大量「单边」误报。配置 compare_start 后，边界之前的行不再新建单边差异。
-- NULL = 不限制（保持原行为）。
ALTER TABLE recon_scenario ADD COLUMN compare_start TIMESTAMP;
