-- sudo를 쓰는 인스턴스의 시스템 변경 내용 보존(Runner가 중지할 때 NAS에 저장하고 다음에 시작할 때 넣는다).
-- home_volume: 접속 이름마다 하나라 홈과 수명이 같다.
--   system_kept: Runner가 이 이름의 시스템을 보존한다고 보고한 적이 있다.
--   system_bytes, system_saved_at: 마지막으로 저장한 크기(압축 전)와 시각. 저장한 것이 없으면 NULL.
--   system_reset: 사용자가 시스템 초기화를 요청했다. 다음에 시작한 인스턴스가 실행되면 꺼진다.
ALTER TABLE home_volume ADD COLUMN system_kept BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE home_volume ADD COLUMN system_bytes BIGINT;
ALTER TABLE home_volume ADD COLUMN system_saved_at TIMESTAMPTZ;
ALTER TABLE home_volume ADD COLUMN system_reset BOOLEAN NOT NULL DEFAULT FALSE;

-- instance: 그 실행에서 일어난 일.
--   system_reset: 만들 때 홈의 초기화 요청을 복사한 값. Runner에 전달한다.
--   system_start: 시작할 때의 결과(APPLIED, NONE, IMAGE_CHANGED). system_end: 끝날 때의 결과(SAVED, TOO_LARGE, SYSTEM_FULL, FAILED).
ALTER TABLE instance ADD COLUMN system_reset BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE instance ADD COLUMN system_start VARCHAR(20);
ALTER TABLE instance ADD COLUMN system_end VARCHAR(20);
