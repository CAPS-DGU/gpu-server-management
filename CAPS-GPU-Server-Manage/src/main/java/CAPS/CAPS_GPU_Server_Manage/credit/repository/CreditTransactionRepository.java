package CAPS.CAPS_GPU_Server_Manage.credit.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditTransaction;

/** 저장은 Spring Data가, 내역 조회와 과금 중인 인스턴스 조회는 CreditTransactionRepositoryCustom이 담당한다. */
public interface CreditTransactionRepository
		extends JpaRepository<CreditTransaction, Long>, CreditTransactionRepositoryCustom {

	/** since 이후 혜택에서 쓴 양의 합(0 이상) */
	@org.springframework.data.jpa.repository.Query("""
			select coalesce(-sum(t.allowanceAmount), 0) from CreditTransaction t
			where t.user.id = :userId and t.createdAt >= :since""")
	java.math.BigDecimal sumAllowanceUsedSince(Long userId, java.time.Instant since);

	/** 연구실 크레딧에서 since(주의 시작) 이후에 정산한 사용분의 합(0 이상) */
	@org.springframework.data.jpa.repository.Query("""
			select coalesce(-sum(t.labAmount), 0) from CreditTransaction t
			where t.lab.id = :labId and t.createdAt >= :since""")
	java.math.BigDecimal sumLabUsedSince(Long labId, java.time.Instant since);

	/** 위의 합을 구성원별로 나눈 것. 한 행은 [사용자 id, 사용분의 합(0 이상)]이다 */
	@org.springframework.data.jpa.repository.Query("""
			select t.user.id, coalesce(-sum(t.labAmount), 0) from CreditTransaction t
			where t.lab.id = :labId and t.createdAt >= :since group by t.user.id""")
	java.util.List<Object[]> sumLabUsedByUserSince(Long labId, java.time.Instant since);

	/** 한 사용자의 원장을 모두 지운다. 계정을 삭제할 때만 쓴다 */
	@org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
	@org.springframework.data.jpa.repository.Query("delete from CreditTransaction t where t.user.id = :userId")
	int deleteByUserId(@org.springframework.data.repository.query.Param("userId") Long userId);
}
