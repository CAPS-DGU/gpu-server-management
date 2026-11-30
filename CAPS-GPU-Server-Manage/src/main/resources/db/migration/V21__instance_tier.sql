-- 인스턴스 티어와 VRAM 선택지(정상원 결정, 2026-11-30).
-- 인스턴스 티어(gpu_grade)는 연산 성능의 등급이다(Mini, Entry, Standard, Plus, Pro, Heavy). 카드 모델은 이름 규칙으로 티어에 들어가고 관리자가 바꿀 수 있다.
-- 사용자는 티어와 VRAM을 고른다. VRAM 선택지(tier 행)는 카드를 나눠 쓰는 것(SLICE, 정확한 가용 크기)과 카드를 통째로 쓰는 것(WHOLE, n장)이 있다.
-- 카드마다 자리를 미리 정하지 않는다. 같은 티어의 카드에 빈 메모리가 있으면 배치한다(gpu_tier, tier_grade를 없앤다).

-- 1. 인스턴스 티어: GiB·시간당 요율, 제공 여부, 카드 모델 이름 규칙(쉼표로 나눈 이름 일부). note는 사용자에게 보이는 설명이다
ALTER TABLE gpu_grade ADD COLUMN credit_per_gib_hour NUMERIC(8,3) NOT NULL DEFAULT 0 CHECK (credit_per_gib_hour >= 0);
ALTER TABLE gpu_grade ADD COLUMN offered BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE gpu_grade ADD COLUMN model_rules VARCHAR(500) NOT NULL DEFAULT '';
ALTER TABLE gpu_grade ALTER COLUMN note TYPE VARCHAR(300);

-- 관리자가 직접 티어를 정한 모델은 규칙을 바꿔도 그대로 둔다
ALTER TABLE gpu_model ADD COLUMN grade_manual BOOLEAN NOT NULL DEFAULT FALSE;

-- 2. VRAM 선택지
ALTER TABLE tier ALTER COLUMN name TYPE VARCHAR(60);
ALTER TABLE tier ADD COLUMN grade_id BIGINT REFERENCES gpu_grade (id);
ALTER TABLE tier ADD COLUMN kind VARCHAR(10) NOT NULL DEFAULT 'SLICE' CHECK (kind IN ('SLICE', 'WHOLE'));
ALTER TABLE tier ADD COLUMN card_count INT NOT NULL DEFAULT 1 CHECK (card_count BETWEEN 1 AND 8);
ALTER TABLE tier ADD COLUMN vram_gib INT CHECK (vram_gib > 0);
ALTER TABLE tier ADD CONSTRAINT tier_slice_one_card CHECK (kind = 'WHOLE' OR card_count = 1);
ALTER TABLE tier ADD CONSTRAINT tier_option_vram CHECK (grade_id IS NULL OR vram_gib IS NOT NULL);
CREATE INDEX idx_tier_grade_id ON tier (grade_id);

-- 3. 여러 카드를 쓰는 인스턴스의 나머지 카드(첫 카드는 instance.gpu_id)
CREATE TABLE instance_gpu (
    instance_id  BIGINT NOT NULL REFERENCES instance (id) ON DELETE CASCADE,
    gpu_id       BIGINT NOT NULL REFERENCES gpu (id),
    PRIMARY KEY (instance_id, gpu_id)
);
CREATE INDEX idx_instance_gpu_gpu ON instance_gpu (gpu_id);

-- 4. 카드별 자리와 크기의 등급 지정은 쓰지 않는다
DROP TABLE gpu_tier;
DROP TABLE tier_grade;

-- 5. 이전 크기는 더 만들지 않는다(지난 인스턴스의 기록으로 남는다)
UPDATE tier SET enabled = FALSE;

-- 6. 이전 등급을 지우고 여섯 티어를 만든다. 요율은 시연용 값이다
UPDATE gpu_model SET grade_id = NULL;
DELETE FROM gpu_grade;
INSERT INTO gpu_grade (name, rank, note, credit_per_gib_hour, model_rules) VALUES
    ('Mini', 1, 'Older small cards (GTX 16, RTX 20). Practice and small models.', 0.200, 'GTX 16, RTX 20'),
    ('Entry', 2, 'RTX 30 series. Classes, practice and small training runs.', 0.250, 'RTX 30'),
    ('Standard', 3, 'RTX 40 series. Everyday training and inference.', 0.350, 'RTX 40'),
    ('Plus', 4, 'RTX 50 series. The newest consumer cards.', 0.400, 'RTX 50'),
    ('Pro', 5, 'Workstation cards with large memory. Research.', 0.300, 'RTX A5000, RTX A6000, RTX 6000 Ada'),
    ('Heavy', 6, 'Data-centre cards for large models.', 0.600, 'A100, H100, H200');

-- 지금 있는 카드 모델을 규칙으로 티어에 넣는다(순위가 낮은 티어의 규칙이 먼저)
UPDATE gpu_model m SET grade_id = (
    SELECT g.id FROM gpu_grade g
    WHERE EXISTS (SELECT 1 FROM unnest(string_to_array(g.model_rules, ',')) AS r(part)
                  WHERE btrim(r.part) <> '' AND position(upper(btrim(r.part)) IN upper(m.name)) > 0)
    ORDER BY g.rank, g.id LIMIT 1);

-- 7. 티어마다 VRAM 선택지. 이름은 "티어 VRAM"이고 요율은 티어 요율 × GiB × 카드 수다
INSERT INTO tier (name, color, usable_mib, compute_mode, disk_quota_gb, credit_per_hour, practice, enabled, grade_id, kind, card_count, vram_gib)
SELECT CASE WHEN o.cards > 1 THEN g.name || ' ' || o.cards || ' × ' || o.vram || ' GB' ELSE g.name || ' ' || o.vram || ' GB' END,
       o.color, o.vram * 1024, 'UNLIMITED', 20, round(g.credit_per_gib_hour * o.vram * o.cards, 2), o.practice, TRUE,
       g.id, o.kind, o.cards, o.vram
FROM (VALUES
    ('Mini', 2, 'SLICE', 1, TRUE, 'GRAY'), ('Mini', 4, 'SLICE', 1, TRUE, 'GRAY'), ('Mini', 8, 'WHOLE', 1, FALSE, 'GRAY'),
    ('Entry', 4, 'SLICE', 1, TRUE, 'GREEN'), ('Entry', 6, 'SLICE', 1, TRUE, 'GREEN'), ('Entry', 12, 'WHOLE', 1, FALSE, 'GREEN'),
    ('Entry', 24, 'WHOLE', 1, FALSE, 'GREEN'),
    ('Standard', 8, 'SLICE', 1, FALSE, 'BLUE'), ('Standard', 16, 'WHOLE', 1, FALSE, 'BLUE'), ('Standard', 24, 'WHOLE', 1, FALSE, 'BLUE'),
    ('Plus', 12, 'WHOLE', 1, FALSE, 'ORANGE'), ('Plus', 16, 'WHOLE', 1, FALSE, 'ORANGE'), ('Plus', 32, 'WHOLE', 1, FALSE, 'ORANGE'),
    ('Pro', 16, 'SLICE', 1, FALSE, 'BLACK'), ('Pro', 24, 'WHOLE', 1, FALSE, 'BLACK'), ('Pro', 48, 'WHOLE', 1, FALSE, 'BLACK'),
    ('Pro', 48, 'WHOLE', 2, FALSE, 'BLACK'),
    ('Heavy', 80, 'WHOLE', 1, FALSE, 'BLACK'), ('Heavy', 80, 'WHOLE', 2, FALSE, 'BLACK'), ('Heavy', 80, 'WHOLE', 4, FALSE, 'BLACK'),
    ('Heavy', 80, 'WHOLE', 8, FALSE, 'BLACK')
) AS o(grade, vram, kind, cards, practice, color)
JOIN gpu_grade g ON g.name = o.grade;
