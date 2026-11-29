-- 장비·티어 단계의 스키마 변경. node, tier, gpu_tier에 행이 없다고 보고 쓴 것이다(이 단계 전의 코드는 세 테이블을 쓰지 않는다).

-- 장비: 서버가 먼저 연결하고 관리자가 등록한다. 서버를 가리는 값, 서버가 알려 준 그래픽카드 요약, 등록 시각을 더하고
-- 상태에 등록 대기(DISCOVERED)와 운영 전(READY)을 더한다.
ALTER TABLE node ADD COLUMN machine_id VARCHAR(64);
UPDATE node SET machine_id = 'legacy-' || id WHERE machine_id IS NULL;
ALTER TABLE node ALTER COLUMN machine_id SET NOT NULL;
ALTER TABLE node ADD CONSTRAINT node_machine_id_key UNIQUE (machine_id);
ALTER TABLE node ADD COLUMN reported_gpus VARCHAR(200);
ALTER TABLE node ADD COLUMN registered_at TIMESTAMPTZ;
ALTER TABLE node DROP CONSTRAINT node_status_check;
ALTER TABLE node ADD CONSTRAINT node_status_check
    CHECK (status IN ('DISCOVERED', 'PENDING', 'READY', 'ACTIVE', 'DRAINING', 'CALIBRATION_FAILED'));
ALTER TABLE node ALTER COLUMN status SET DEFAULT 'DISCOVERED';

-- 티어: 버전 칸을 없애고 이름 하나로 구분한다. 이름은 하나뿐이다.
ALTER TABLE tier DROP CONSTRAINT tier_name_version_key;
ALTER TABLE tier DROP COLUMN version;
ALTER TABLE tier ADD CONSTRAINT tier_name_key UNIQUE (name);

-- 카드에 둔 티어의 자리 수. 한 줄이 "이 카드에 이 티어의 자리 몇 개"다.
ALTER TABLE gpu_tier ADD COLUMN slots INT NOT NULL DEFAULT 1 CHECK (slots >= 1);
ALTER TABLE gpu_tier ALTER COLUMN slots DROP DEFAULT;

-- 연산 제한: 관리자가 적는 비율 칸을 없애고(그 칸을 쓰던 제약 둘도 함께 지워진다), 제한을 걸지 말지만 남긴다.
ALTER TABLE tier DROP COLUMN compute_share_pct;
ALTER TABLE tier DROP CONSTRAINT tier_compute_mode_check;
UPDATE tier SET compute_mode = 'SHARE';
ALTER TABLE tier ADD CONSTRAINT tier_compute_mode_check CHECK (compute_mode IN ('SHARE', 'UNLIMITED'));
ALTER TABLE tier ALTER COLUMN compute_mode SET DEFAULT 'SHARE';

-- 인스턴스가 배치될 때 받은 연산 상한(%). 제한을 끈 티어면 비어 있다.
ALTER TABLE instance ADD COLUMN compute_limit_pct SMALLINT CHECK (compute_limit_pct BETWEEN 1 AND 100);

-- 장비를 지워도 그 장비의 이벤트는 남기고 장비 칸만 비운다. 등록 대기 서버에도 연결 이벤트가 있어, 이것이 없으면 지울 수 없다.
ALTER TABLE event DROP CONSTRAINT event_node_id_fkey;
ALTER TABLE event ADD CONSTRAINT event_node_id_fkey
    FOREIGN KEY (node_id) REFERENCES node (id) ON DELETE SET NULL;
