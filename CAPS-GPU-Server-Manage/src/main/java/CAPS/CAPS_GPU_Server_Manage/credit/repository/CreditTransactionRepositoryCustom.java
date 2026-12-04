package CAPS.CAPS_GPU_Server_Manage.credit.repository;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath.Charging;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditTransaction;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditSearchCondition;

/** QueryDSL로 작성하는 크레딧 쿼리 */
public interface CreditTransactionRepositoryCustom {

	/** userId 사용자의 크레딧 내역. 최신순이고 사용분의 인스턴스를 함께 조회한다. */
	Page<CreditTransaction> findByUserId(Long userId, Pageable pageable);

	/** 관리자의 크레딧 내역. 최신순이고 대상 사용자, 사용분의 인스턴스, 처리한 관리자를 함께 조회한다. */
	Page<CreditTransaction> search(CreditSearchCondition condition, Pageable pageable);

	/**
	 * 연구실 크레딧에서 낸 사용분. 최신순이고 사용자와 인스턴스를 함께 조회한다. userId가 있으면 그 구성원의 것만 조회한다
	 */
	Page<CreditTransaction> findByLabId(Long labId, Long userId, Pageable pageable);

	/** labId 연구실이 내는 과금 중인 인스턴스. 연구실의 이번 주 남은 크레딧과 감소 속도를 구할 때 사용한다 */
	List<CAPS.CAPS_GPU_Server_Manage.credit.domain.LabCharging> findChargingByLabId(Long labId);

	/** userId 사용자의 과금 중인 인스턴스: 실행을 시작했고 아직 끝나지 않은 것 중 사용자 자신의 크레딧에서 내는 것. 추정 잔액과 감소 속도를 구할 때 사용한다 */
	List<Charging> findChargingByUserId(Long userId);
}
