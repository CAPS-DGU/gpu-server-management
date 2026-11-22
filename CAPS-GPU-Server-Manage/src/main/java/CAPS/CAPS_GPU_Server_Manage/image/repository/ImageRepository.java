package CAPS.CAPS_GPU_Server_Manage.image.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;

/** 저장과 단건 조회는 Spring Data가, 목록 정렬과 기본 이미지 변경은 ImageRepositoryCustom이 담당한다. */
public interface ImageRepository extends JpaRepository<Image, Long>, ImageRepositoryCustom {

	/** 기본 이미지. 하나뿐이다(DB의 유니크 인덱스) */
	Optional<Image> findByDefaultImageTrue();
}
