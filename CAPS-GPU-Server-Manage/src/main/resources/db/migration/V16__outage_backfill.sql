-- 지난 보고 끊김을 이벤트(NODE_OFFLINE → 다음 NODE_ONLINE)에서 옮겨 온다. 상태 페이지의 90일 기록에 쓰인다.
-- 시작은 끊김 이벤트 시각 − 판정 기준(payload의 offlineSeconds, 없으면 30초), 끝은 다음 재개 이벤트 시각이다.
-- 원인은 알 수 없고(UNKNOWN), 지난 일이므로 확인한 것으로 둔다(관리자 개요에 올라오지 않는다). 재개 이벤트가 없는 끊김은 감시 작업이 연다.
INSERT INTO node_outage (node_id, started_at, detected_at, ended_at, cause, acknowledged_at)
SELECT o.node_id,
       o.created_at - make_interval(secs => COALESCE((o.payload ->> 'offlineSeconds')::int, 30)),
       o.created_at,
       n.created_at,
       'UNKNOWN',
       now()
FROM event o
JOIN LATERAL (
    SELECT e.created_at
    FROM event e
    WHERE e.node_id = o.node_id AND e.type = 'NODE_ONLINE' AND e.created_at > o.created_at
    ORDER BY e.created_at
    LIMIT 1
) n ON true
WHERE o.type = 'NODE_OFFLINE'
  AND o.node_id IS NOT NULL
  AND NOT EXISTS (
      SELECT 1 FROM node_outage x
      WHERE x.node_id = o.node_id AND x.started_at < n.created_at AND (x.ended_at IS NULL OR x.ended_at > o.created_at));
