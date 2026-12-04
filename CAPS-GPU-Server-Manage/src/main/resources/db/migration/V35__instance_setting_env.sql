-- 인스턴스 설정에 환경 변수를 더한다. 그 이름의 인스턴스를 다음에 시작할 때 컨테이너의 환경 변수로 넣는다
-- (SSH 세션과 JupyterLab에서 보인다). 이름마다 하나이고, 설정을 지우면 함께 지운다.
CREATE TABLE instance_setting_env (
    ssh_username VARCHAR(45)   NOT NULL REFERENCES instance_setting (ssh_username) ON DELETE CASCADE,
    name         VARCHAR(64)   NOT NULL,
    value        VARCHAR(1000) NOT NULL,
    PRIMARY KEY (ssh_username, name)
);
