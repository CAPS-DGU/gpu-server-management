-- 공지의 영어 제목과 내용(선택). 화면은 영어로 보는 사용자에게 영어가 있으면 영어를, 없으면 기본(한국어) 내용을 보인다.
ALTER TABLE notice ADD COLUMN title_en VARCHAR(120);
ALTER TABLE notice ADD COLUMN body_en VARCHAR(2000);
