package CAPS.CAPS_GPU_Server_Manage.user.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import CAPS.CAPS_GPU_Server_Manage.user.domain.UserStatus;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import jakarta.persistence.LockModeType;

/** 단건 조회와 잠금은 Spring Data가, 조건이 붙는 목록 조회는 UserRepositoryCustom이 담당한다. */
public interface UserRepository extends JpaRepository<User, Long>, UserRepositoryCustom {

	/** 로그인용. 응답에 소속이 포함되므로 연구실까지 함께 조회한다. */
	@EntityGraph(attributePaths = "lab")
	Optional<User> findByStudentNo(String studentNo);

	@EntityGraph(attributePaths = "lab")
	Optional<User> findWithLabById(Long id);

	/** 가입 명단과 맞춰 볼 승인 대기 계정 */
	List<User> findByStatusAndStudentNoIn(UserStatus status, Collection<String> studentNos);

	/** 가입 명단의 반 보기: 학번으로 계정 찾기 */
	List<User> findByStudentNoIn(Collection<String> studentNos);

	/**
	 * 사용자의 행을 잠그고 조회한다. 트랜잭션이 끝날 때까지 같은 사용자의 행을 잠그려는 다른 요청은 여기서 기다린다.
	 * "지금 몇 개인지 세고 하나 추가한다" 같은 처리가 한 번에 하나씩만 실행되도록 할 때 사용한다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<User> findWithLockById(Long id);

	/**
	 * ids의 사용자 행을 id가 작은 것부터 순서대로 잠그고 조회한다. 없는 id는 결과에 포함되지 않는다.
	 * 여러 계정을 한꺼번에 수정하는 요청끼리 데드락이 발생하지 않도록, 잠그는 순서를 항상 같게 한다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	List<User> findWithLockByIdInOrderByIdAsc(Collection<Long> ids);

	boolean existsByStudentNo(String studentNo);

	/** 연구실의 구성원. 책임자가 먼저, 그 안에서는 이름순이다 */
	List<User> findByLabIdOrderByLabHeadDescNameAscIdAsc(Long labId);

	/** 연구실의 책임자. 이름순 */
	List<User> findByLabIdAndLabHeadTrueOrderByNameAscIdAsc(Long labId);

	/** 모든 연구실의 책임자. 연구실을 함께 조회한다 */
	@EntityGraph(attributePaths = "lab")
	List<User> findByLabHeadTrueOrderByNameAscIdAsc();

	/** 명단 일괄 처리: 학번들의 계정 */
	java.util.List<User> findAllByStudentNoIn(java.util.Collection<String> studentNos);
}
