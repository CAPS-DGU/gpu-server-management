-- 인스턴스 설정. 접속 이름마다 하나이고, 같은 이름으로 다시 시작해도 이어진다(홈과 수명이 같다).
-- 행이 없으면 기본값이다(메모 없음, 삭제 방지 끔, 자동 중지 끔). 홈을 지우면 함께 지운다.
CREATE TABLE instance_setting (
    ssh_username     VARCHAR(45)  PRIMARY KEY REFERENCES home_volume (ssh_username) ON DELETE CASCADE,
    memo             VARCHAR(200),
    delete_protected BOOLEAN      NOT NULL DEFAULT FALSE,
    auto_stop_hours  INT          CHECK (auto_stop_hours BETWEEN 1 AND 720),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);
