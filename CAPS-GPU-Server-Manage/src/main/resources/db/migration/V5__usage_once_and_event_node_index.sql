-- 사용분(USAGE)은 어느 인스턴스의 것인지가 있어야 하고, 한 인스턴스에 한 줄뿐이다.
-- 같은 인스턴스를 두 번 정산하려 하면 DB가 막는다.
ALTER TABLE credit_transaction ADD CONSTRAINT credit_transaction_usage_instance_check
    CHECK (type <> 'USAGE' OR instance_id IS NOT NULL);
CREATE UNIQUE INDEX uq_credit_tx_usage_instance ON credit_transaction (instance_id) WHERE type = 'USAGE';

-- 장비의 이벤트를 찾는 일(장비로 거르는 이벤트 피드, 10초마다 도는 보고 끊김 감시, 장비를 지울 때 이벤트의 장비 칸 비우기)이
-- 이벤트 전체를 훑지 않게 한다.
CREATE INDEX idx_event_node ON event (node_id, id DESC) WHERE node_id IS NOT NULL;
