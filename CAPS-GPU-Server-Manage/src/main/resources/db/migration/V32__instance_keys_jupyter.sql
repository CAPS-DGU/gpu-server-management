-- 인스턴스 설정에 JupyterLab 사용 여부와 접속에 쓸 SSH 키 선택을 더한다.
-- jupyter: 끄면 다음에 시작할 때 JupyterLab을 켜지 않는다(기본 켬).
-- restrict_keys: 켜면 instance_setting_key에 고른 키로만 접속할 수 있다(기본은 계정의 모든 키). 고른 키를 지우면 선택에서도 빠진다.
ALTER TABLE instance_setting ADD COLUMN jupyter BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE instance_setting ADD COLUMN restrict_keys BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE instance_setting_key (
    ssh_username VARCHAR(45) NOT NULL REFERENCES instance_setting (ssh_username) ON DELETE CASCADE,
    ssh_key_id   BIGINT      NOT NULL REFERENCES ssh_key (id) ON DELETE CASCADE,
    PRIMARY KEY (ssh_username, ssh_key_id)
);
