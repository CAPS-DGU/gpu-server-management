package CAPS.CAPS_GPU_Server_Manage.credit.repository;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath.Charging;
import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditTransaction;
import CAPS.CAPS_GPU_Server_Manage.credit.dto.CreditSearchCondition;

/** QueryDSL로 쓰는 크레딧 쿼리 */
public interface CreditTransactionRepositoryCustom {

	/** 그 사용자의 크레딧 내역. 최신순이고 사용분의 인스턴스를 함께 읽는다. */
	Page<CreditTransaction> findByUserId(Long userId, Pageable pageable);

	/** 관리자의 크레딧 이력. 최신순이고 대상 사용자, 사용분의 인스턴스, 처리한 관리자를 함께 읽는다. */
	Page<CreditTransaction> search(CreditSearchCondition condition, Pageable pageable);

	/** 그 사용자의 과금 중인 인스턴스: 실행을 시작했고 아직 끝나지 않은 것. 추정 잔액과 감소 속도를 구할 때 쓴다 */
	List<Charging> findChargingByUserId(Long userId);
}
