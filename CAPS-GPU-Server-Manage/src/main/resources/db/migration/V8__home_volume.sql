-- 사용자 홈. 홈은 NAS에 접속 이름마다 하나씩 있는 디스크 이미지이고, 그 접속 이름의 인스턴스가 실행되는 장비에서 마운트된다.
-- 같은 접속 이름으로 인스턴스를 다시 만들면 홈을 이어받는다. 크기는 그 이름으로 만든 인스턴스의 디스크 할당량 중 가장 큰 값이다(줄지 않는다).
-- 사용량은 Runner가 하트비트로 알린다. 삭제는 백엔드가 요청하고(보존 기간이 지났거나 소유자, 관리자가 지웠을 때) Runner가 지운 뒤 알린다.
CREATE TABLE home_volume (
    ssh_username         VARCHAR(45) PRIMARY KEY,
    user_id              BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    size_gb              INT         NOT NULL CHECK (size_gb > 0),
    used_mib             INT,
    total_mib            INT,
    last_used_at         TIMESTAMPTZ,
    delete_requested_at  TIMESTAMPTZ,
    deleted_at           TIMESTAMPTZ,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_home_volume_user ON home_volume (user_id);
