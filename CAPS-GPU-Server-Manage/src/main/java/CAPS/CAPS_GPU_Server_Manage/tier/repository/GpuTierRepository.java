package CAPS.CAPS_GPU_Server_Manage.tier.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuTier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuTierId;

/** 카드에 둔 자리의 저장과 삭제는 Spring Data가, 한 티어의 자리를 둔 카드 조회와 사용 중인 자리 조회는 GpuTierRepositoryCustom이 담당한다. */
public interface GpuTierRepository extends JpaRepository<GpuTier, GpuTierId>, GpuTierRepositoryCustom {

	/** 카드에 둔 자리 전체 */
	List<GpuTier> findByIdGpuId(Long gpuId);
}
