-- Runner 연동 단계의 스키마 변경. 장비마다 도는 Runner가 백엔드에 붙는 데 필요한 값을 더한다.

-- 장비별 토큰. 공용 토큰(app.runner.api-token)은 연결 보고에만 쓰고, 그 밖의 보고와 동기화는 장비별 토큰으로 한다.
-- 토큰 원문은 저장하지 않고 SHA-256(16진수 64자)만 저장한다. 비어 있으면 다음 연결 보고가 새 토큰을 발급한다.
ALTER TABLE node ADD COLUMN token_hash VARCHAR(64);
ALTER TABLE node ADD CONSTRAINT node_token_hash_key UNIQUE (token_hash);
ALTER TABLE node ADD COLUMN token_issued_at TIMESTAMPTZ;

-- 카드를 지금 배치에 쓸 수 없는 이유. Runner가 하트비트로 알린다(XID, EXTERNAL_PROCESS, OVER_SHARE, NEEDS_CALIBRATION 등).
-- 비어 있으면 쓸 수 있는 카드다. 이유가 있는 카드의 자리는 사용자에게 열린 자리로 세지 않는다.
ALTER TABLE gpu ADD COLUMN unavailable_reason VARCHAR(30);

-- 인스턴스의 역방향 터널 포트(EC2 루프백). 배치될 때 백엔드가 정하고, SSH 게이트웨이가 접속 이름으로 찾아 이 포트로 보낸다.
-- 활성 인스턴스끼리는 겹치지 않는다.
ALTER TABLE instance ADD COLUMN tunnel_port INT CHECK (tunnel_port BETWEEN 1024 AND 65535);
CREATE UNIQUE INDEX uq_instance_active_tunnel_port ON instance (tunnel_port)
    WHERE tunnel_port IS NOT NULL AND status IN ('REQUESTED', 'PROVISIONING', 'RUNNING', 'STOPPING');

-- 인스턴스의 GPU 메모리 사용량. 컨테이너 안의 값(HAMi가 가상화한 값)이 아니라 호스트 NVML로 잰 값이고, Runner가 하트비트로 알린다.
ALTER TABLE instance ADD COLUMN vram_used_mib INT;
ALTER TABLE instance ADD COLUMN vram_peak_mib INT;
ALTER TABLE instance ADD COLUMN usage_reported_at TIMESTAMPTZ;
