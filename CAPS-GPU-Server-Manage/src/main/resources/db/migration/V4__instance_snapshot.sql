-- 인스턴스의 사양은 만든 때의 값으로 남긴다. 가용 크기와 요율처럼 디스크 할당량과 이미지 주소도 인스턴스에 복사해 둔다.
-- 티어의 디스크 할당량이나 이미지의 주소를 나중에 고쳐도, 이미 만든 인스턴스가 받은 값은 바뀌지 않는다.
-- 이미 있는 인스턴스는 지금의 티어와 이미지 값으로 채운다.
ALTER TABLE instance ADD COLUMN disk_quota_gb INT;
ALTER TABLE instance ADD COLUMN image_reference VARCHAR(255);
UPDATE instance SET disk_quota_gb = tier.disk_quota_gb FROM tier WHERE tier.id = instance.tier_id;
UPDATE instance SET image_reference = image.reference FROM image WHERE image.id = instance.image_id;
ALTER TABLE instance ALTER COLUMN disk_quota_gb SET NOT NULL;
ALTER TABLE instance ALTER COLUMN image_reference SET NOT NULL;
