-- 소프트웨어 이미지를 고를 수 있게 한다(정상원 결정, 2026-12-02): 배포판(Ubuntu, Debian, RHEL 계열)과 기본 패키지 포함 여부.
-- os_family는 화면에서 배포판을 묶는 값이고 os_name은 표시 이름이다(예: Ubuntu 24.04).
-- with_packages가 참이면 Python, PyTorch, JupyterLab이 들어 있다. 거짓이면 운영체제와 기본 도구만 있고 브라우저 도구(JupyterLab)는 없다.
-- calibration_image_id는 이 이미지의 인스턴스를 배치할 때 대신 쓸 보정 결과의 이미지다. 보정은 이미지 안에서 PyTorch로 재는데,
-- 패키지가 없는 이미지는 잴 수 없고 배포판만 다른 이미지는 같은 드라이버와 같은 그래픽카드에서 결과가 같으므로 기본 이미지의 결과를 쓴다.
ALTER TABLE image ADD COLUMN os_family VARCHAR(20) NOT NULL DEFAULT 'UBUNTU';
ALTER TABLE image ADD COLUMN os_name VARCHAR(40) NOT NULL DEFAULT 'Ubuntu 24.04';
ALTER TABLE image ADD COLUMN with_packages BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE image ADD COLUMN calibration_image_id BIGINT REFERENCES image (id);
ALTER TABLE image ADD CONSTRAINT image_calibration_not_self CHECK (calibration_image_id IS NULL OR calibration_image_id <> id);
