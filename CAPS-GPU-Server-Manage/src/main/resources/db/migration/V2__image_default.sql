-- 기본 이미지는 하나뿐이다. is_default가 참인 행이 둘이 되면 DB가 막는다.
CREATE UNIQUE INDEX uq_image_default ON image (is_default) WHERE is_default;
