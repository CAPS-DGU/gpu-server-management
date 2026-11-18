package CAPS.CAPS_GPU_Server_Manage.user.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;

public interface UserRepository extends JpaRepository<User, Long> {

	/** 로그인용. 응답에 소속이 들어가므로 연구실까지 함께 읽는다. */
	@EntityGraph(attributePaths = "lab")
	Optional<User> findByStudentNo(String studentNo);

	@EntityGraph(attributePaths = "lab")
	Optional<User> findWithLabById(Long id);

	boolean existsByStudentNo(String studentNo);
}
