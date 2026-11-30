package CAPS.CAPS_GPU_Server_Manage.instance.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceScope;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSearchCondition;

/** QueryDSL로 작성하는 인스턴스 쿼리 */
public interface InstanceRepositoryCustom {

	/**
	 * userId 사용자의 활성 인스턴스 수. 사용자의 동시 인스턴스 상한을 확인할 때 사용한다.
	 * 서버의 마지막 보고가 lostBefore보다 앞인 인스턴스(연락 끊김)는 세지 않는다. 사용자가 다른 서버에서 새로 시작할 수 있게 한다
	 */
	long countActiveByUserId(Long userId, java.time.Instant lostBefore);

	/** sshUsername을 접속 이름으로 사용하는 활성 인스턴스가 있는지 */
	boolean existsActiveBySshUsername(String sshUsername);

	/** 내 인스턴스 목록. 최신순이고 티어를 함께 조회한다. */
	Page<Instance> findOwned(Long userId, InstanceScope scope, Pageable pageable);

	/** 상세 조회에 사용하는 한 건. 소유자, 티어, 이미지를 함께 조회한다. */
	Optional<Instance> findDetailById(Long instanceId);

	/** 관리자의 인스턴스 목록. 최신순이고 소유자, 티어, 배치된 카드와 장비를 함께 조회한다. */
	Page<Instance> search(InstanceSearchCondition condition, Pageable pageable);

	/**
	 * createdBefore보다 먼저 요청됐는데 아직 어느 카드에도 배치되지 않은 활성 인스턴스의 id. Runner가 가져가지 않은 요청이다.
	 * 접수 상태(REQUESTED)인 인스턴스와 배치 전에 종료를 요청한 인스턴스(STOPPING)가 포함된다.
	 */
	List<Long> findUnansweredIds(Instant createdBefore);

	/**
	 * 한 장비의 Runner에 보낼 활성 인스턴스. 그 장비의 카드에 배치된 것과, 아직 배치되지 않은 접수 상태(REQUESTED) 중 tierIds의 티어인 것이다.
	 * tierIds가 비어 있으면 배치 전 인스턴스는 포함하지 않는다. 소유자, 티어, 배치된 카드와 장비를 함께 조회한다. 요청 순서(id순)다.
	 */
	List<Instance> findForRunner(Long nodeId, Collection<Long> tierIds);

	/** 카드에 배치된 이 티어의 활성 인스턴스 중 연산 상한을 받은 값별 개수. 1%를 더 받는 자리를 몇 개 줬는지 셀 때 사용한다 */
	long countActiveOnCardWithComputeLimit(Long gpuId, Long tierId, int computeLimitPct);

	/** 실행 중(RUNNING)이고 터널 포트가 정해진 인스턴스. 소유자를 함께 조회한다. SSH 게이트웨이의 접속 경로다 */
	List<Instance> findRunningWithTunnel();

	/** 활성 인스턴스가 이 터널 포트를 쓰고 있는지 */
	boolean existsActiveByTunnelPort(int tunnelPort);

	/** 노트북 터널 포트를 쓰는 활성 인스턴스가 있는지 */
	boolean existsActiveByNotebookTunnelPort(int notebookTunnelPort);
}
