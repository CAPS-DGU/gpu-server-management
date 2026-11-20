package CAPS.CAPS_GPU_Server_Manage.credit.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditTransaction;

/** 저장은 Spring Data가, 내역 조회와 과금 중인 인스턴스 읽기는 CreditTransactionRepositoryCustom이 맡는다. */
public interface CreditTransactionRepository
		extends JpaRepository<CreditTransaction, Long>, CreditTransactionRepositoryCustom {
}
