package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuTier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuTierId;

/** 카드에 둔 자리의 저장과 삭제는 Spring Data가, 티어로 카드를 찾는 일과 사용 중인 자리는 GpuTierRepositoryCustom이 맡는다. */
public interface GpuTierRepository extends JpaRepository<GpuTier, GpuTierId>, GpuTierRepositoryCustom {

	/** 그 카드에 둔 자리 전부 */
	List<GpuTier> findByIdGpuId(Long gpuId);
}
