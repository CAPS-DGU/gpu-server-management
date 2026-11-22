package CAPS.CAPS_GPU_Server_Manage.node.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;

/** 장비와 모델을 함께 조회하는 목록, 잠금, 일괄 삭제는 GpuRepositoryCustom이 담당한다. */
public interface GpuRepository extends JpaRepository<Gpu, Long>, GpuRepositoryCustom {
}
