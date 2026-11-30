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
}
