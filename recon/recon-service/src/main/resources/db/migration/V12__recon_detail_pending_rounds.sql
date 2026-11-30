-- 两轮确认（F96）口径修正：升级条件①（对端拉取推进）额外要求"进入 pending 后至少再经历一轮对账仍配不上"。
-- 背景：对账周期 30min、拉取周期 15min，且二者常同时触发；仅凭"对端又拉过一次"升级，
-- 会让刚出现、下一轮就会配平的时序性单边差异立刻变成 confirmed（观察期形同虚设）。
ALTER TABLE recon_detail ADD COLUMN IF NOT EXISTS pending_rounds int NOT NULL DEFAULT 0;
COMMENT ON COLUMN recon_detail.pending_rounds IS '进入 pending 后被对账再次观测到的轮次；>=1 才允许 peer_advanced 升级';
