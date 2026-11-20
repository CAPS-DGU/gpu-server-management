package CAPS.CAPS_GPU_Server_Manage.user.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import jakarta.persistence.LockModeType;

/** 단건 조회와 잠금은 Spring Data가, 조건이 붙는 목록 조회는 UserRepositoryCustom이 맡는다. */
public interface UserRepository extends JpaRepository<User, Long>, UserRepositoryCustom {

	/** 로그인용. 응답에 소속이 들어가므로 연구실까지 함께 읽는다. */
	@EntityGraph(attributePaths = "lab")
	Optional<User> findByStudentNo(String studentNo);

	@EntityGraph(attributePaths = "lab")
	Optional<User> findWithLabById(Long id);

	/**
	 * 그 사용자의 행을 잠그고 읽는다. 트랜잭션이 끝날 때까지 같은 사용자의 다른 요청은 여기서 기다린다.
	 * "지금 몇 개인지 세고 하나 더한다" 같은 처리를 한 번에 하나씩만 하게 할 때 쓴다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<User> findWithLockById(Long id);

	/**
	 * 그 사용자들의 행을 id가 작은 것부터 차례로 잠그고 읽는다. 없는 id는 결과에 없다.
	 * 여러 계정을 한꺼번에 고치는 요청끼리 서로를 기다리다 멈추지 않게, 잠그는 순서를 언제나 같게 한다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	List<User> findWithLockByIdInOrderByIdAsc(Collection<Long> ids);

	boolean existsByStudentNo(String studentNo);
}
