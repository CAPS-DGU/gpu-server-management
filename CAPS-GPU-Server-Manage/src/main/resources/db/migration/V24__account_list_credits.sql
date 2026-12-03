-- 명단 일괄 처리의 계정 만들기에서 줄마다 가입 크레딧을 줄 수 있다(정상원 결정, 2026-12-03).
-- 기록에는 그 줄에서 실제로 준 크레딧을 남긴다. 주지 않은 줄은 NULL이다
ALTER TABLE account_batch_item ADD COLUMN credits NUMERIC(12,2) CHECK (credits > 0);
