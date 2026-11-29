package CAPS.CAPS_GPU_Server_Manage.lab.repository;

import java.util.List;
import java.util.Optional;

import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabResponse;

/** QueryDSL로 작성하는 연구실 쿼리. 연구실마다 구성원 수, 장비 수, 구성원의 정산된 잔액 합을 함께 조회한다. */
public interface LabRepositoryCustom {

	/** 만든 순서대로 */
	List<LabResponse> findAllWithStats();

	Optional<LabResponse> findWithStats(Long labId);
}
