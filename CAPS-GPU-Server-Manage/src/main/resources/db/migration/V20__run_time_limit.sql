-- 실행 시간 상한: 카드를 나눠 쓰는 사양의 인스턴스는 관리자가 정한 시간(기본 4시간)이 지나면 저절로 중지된다(30분 전에 알림, 홈은 그대로).
-- 카드 한 장을 다 쓰는 사양에는 상한이 없다(정상원 결정, 2026-11-30). 0시간이면 끈다.
CREATE TABLE app_setting (
    key         VARCHAR(50)  PRIMARY KEY,
    value       VARCHAR(200) NOT NULL,
    updated_by  BIGINT       REFERENCES users (id) ON DELETE SET NULL,
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
INSERT INTO app_setting (key, value) VALUES ('run-time-limit-hours', '4'), ('run-time-warning-minutes', '30');

-- 종료 예고를 보낸 시각(한 번만 보낸다)
ALTER TABLE instance ADD COLUMN run_limit_warned_at TIMESTAMPTZ;
