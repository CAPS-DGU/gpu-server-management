-- 자동 업데이트로 보고가 끊긴 경우(UPDATE)를 중단 원인에 추가한다. V27에서 원인 값만 추가하고 이 제약을 고치지 않아,
-- 업데이트를 마치고 돌아온 장비의 하트비트가 실패했다.
ALTER TABLE node_outage DROP CONSTRAINT node_outage_cause_check;
ALTER TABLE node_outage ADD CONSTRAINT node_outage_cause_check
    CHECK (cause IN ('NETWORK', 'RUNNER_RESTART', 'REBOOT', 'BACKEND_RESTART', 'UNKNOWN', 'UPDATE'));
