-- 처음 실행할 때만 들어가는 기본값 (INSERT IGNORE → 이미 있으면 그대로). updated_at = 1 이라 화면에서 고치면 항상 그 값이 이긴다.
INSERT IGNORE INTO bjj_profile (id, belt, stripes, started_on, last_stripe_on, updated_at) VALUES
 ('me', '흰띠', 0, '2026-01-01', NULL, 1);
INSERT IGNORE INTO body_profile (id, height_cm, updated_at) VALUES ('me', 172.0, 1);
