package CAPS.CAPS_GPU_Server_Manage.node.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;

/** QueryDSL로 작성한 쿼리는 GpuRepositoryCustom에 있다. */
public interface GpuRepository extends JpaRepository<Gpu, Long>, GpuRepositoryCustom {
}
