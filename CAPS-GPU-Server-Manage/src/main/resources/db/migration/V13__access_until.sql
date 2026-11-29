-- 이용 기간: 계정마다 선택적으로 끝나는 날(서울 날짜, 그날까지 이용). 비어 있으면 끝이 없다(지금까지와 같다).
-- 명단에 정해 두면 그 명단으로 승인한 계정에 복사한다(예: 수업 계정은 학기 끝까지).
ALTER TABLE users ADD COLUMN access_until DATE;
ALTER TABLE roster ADD COLUMN access_until DATE;
