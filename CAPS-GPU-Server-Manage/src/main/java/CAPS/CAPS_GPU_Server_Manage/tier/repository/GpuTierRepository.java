package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuTier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuTierId;

/** QueryDSL로 작성한 쿼리는 GpuTierRepositoryCustom에 있다. */
public interface GpuTierRepository extends JpaRepository<GpuTier, GpuTierId>, GpuTierRepositoryCustom {

	/** 카드에 지정한 자리 전체 */
	List<GpuTier> findByIdGpuId(Long gpuId);
}
