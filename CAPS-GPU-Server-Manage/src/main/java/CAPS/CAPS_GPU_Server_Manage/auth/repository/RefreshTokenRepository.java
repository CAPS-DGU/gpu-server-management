package CAPS.CAPS_GPU_Server_Manage.auth.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.auth.domain.RefreshToken;

/** 저장과 단건 조회는 Spring Data가, 조건이 붙는 조회와 일괄 삭제는 RefreshTokenRepositoryCustom이 담당한다. */
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long>, RefreshTokenRepositoryCustom {
}
