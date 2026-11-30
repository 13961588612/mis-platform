-- update_seq 发号必须严格单调：CACHE 100 会让连接池中不同会话各缓存 100 个号，
-- 复用时可能吐出比已提交水位更小的号；消费口径 update_seq > 游标 AND <= 水位，
-- 号一旦被游标越过，该行就永久不进对账数据集（表现为"两边都有数据却报单边差异"且无法自愈）。
ALTER SEQUENCE recon_update_seq CACHE 1;
