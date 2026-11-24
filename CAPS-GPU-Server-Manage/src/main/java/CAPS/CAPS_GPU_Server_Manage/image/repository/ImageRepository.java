package CAPS.CAPS_GPU_Server_Manage.image.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;

/** QueryDSL로 작성한 쿼리와 테이블 잠금은 ImageRepositoryCustom에 있다. */
public interface ImageRepository extends JpaRepository<Image, Long>, ImageRepositoryCustom {

	/** 기본 이미지. 하나뿐이다(DB의 유니크 인덱스) */
	Optional<Image> findByDefaultImageTrue();
}
