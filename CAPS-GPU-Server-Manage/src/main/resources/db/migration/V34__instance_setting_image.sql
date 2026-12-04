-- 인스턴스 설정에 다음에 시작할 때 쓸 소프트웨어 이미지를 더한다.
-- image_id: 중지된 인스턴스의 설정에서 고른 이미지. NULL이면 마지막으로 실행한 이미지 그대로다.
-- 그 이름으로 인스턴스를 시작하면 비운다(그때부터는 그 인스턴스의 이미지가 기준이다). 이미지를 지우면 선택도 없어진다.
ALTER TABLE instance_setting ADD COLUMN image_id BIGINT REFERENCES image (id) ON DELETE SET NULL;
