package CAPS.CAPS_GPU_Server_Manage.lab.repository;

import java.util.List;
import java.util.Optional;

import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabResponse;

/** QueryDSL로 쓰는 연구실 쿼리. 연구실마다 구성원 수와 구성원 잔액의 합을 함께 읽는다. */
public interface LabRepositoryCustom {

	/** 만든 순서대로 */
	List<LabResponse> findAllWithStats();

	Optional<LabResponse> findWithStats(Long labId);
}
