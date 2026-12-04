-- 장비 자동 업데이트: runner 버전, 업데이트 상태와 사유, 시작 시각, 마지막으로 마친 시각
ALTER TABLE node ADD COLUMN runner_version VARCHAR(40);
ALTER TABLE node ADD COLUMN update_state VARCHAR(20);
ALTER TABLE node ADD COLUMN update_message VARCHAR(300);
ALTER TABLE node ADD COLUMN update_started_at TIMESTAMPTZ;
ALTER TABLE node ADD COLUMN last_update_at TIMESTAMPTZ;
