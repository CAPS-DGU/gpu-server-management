-- 크레딧 주기를 주 단위(월요일 0시, 서울)로 맞춘다(TF장 정상원, 2026-12-03). 혜택의 크레딧은 매달이 아니라 매주 다시 채워진다.
-- 이미 만든 혜택은 한 해에 주는 양이 같도록 월 크레딧을 주 단위로 바꾼다(× 12 ÷ 52, 소수 둘째 자리, 최소 0.01).
ALTER TABLE privilege RENAME COLUMN monthly_credits TO weekly_credits;
UPDATE privilege SET weekly_credits = GREATEST(ROUND(weekly_credits * 12 / 52, 2), 0.01);
