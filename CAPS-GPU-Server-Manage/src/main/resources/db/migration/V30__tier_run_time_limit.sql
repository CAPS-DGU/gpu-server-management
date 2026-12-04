-- 실행 시간 제한을 VRAM 선택지마다 정한다. NULL이면 제한이 없다.
-- 지금까지는 설정 하나(run-time-limit-hours)가 카드를 나눠 쓰는 선택지 전체에 적용되고, 카드를 통째로 쓰는 선택지에는 제한이 없었다.
-- 그 값을 카드를 나눠 쓰는 선택지에 옮기고(0이면 제한 없음), 설정은 지운다. 알림 시간(run-time-warning-minutes)은 그대로 설정에 둔다.
ALTER TABLE tier ADD COLUMN run_time_limit_hours INT CHECK (run_time_limit_hours BETWEEN 1 AND 720);

UPDATE tier SET run_time_limit_hours = s.hours
FROM (SELECT COALESCE((SELECT CASE WHEN value ~ '^[0-9]+$' THEN value::int END
                       FROM app_setting WHERE key = 'run-time-limit-hours'), 4) AS hours) s
WHERE tier.kind = 'SLICE' AND s.hours BETWEEN 1 AND 720;

DELETE FROM app_setting WHERE key = 'run-time-limit-hours';
