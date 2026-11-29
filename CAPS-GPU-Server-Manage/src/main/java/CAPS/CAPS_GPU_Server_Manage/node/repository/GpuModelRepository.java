package CAPS.CAPS_GPU_Server_Manage.node.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.node.domain.GpuModel;

/** 그래픽카드 모델. 측정 보고가 모델을 찾거나 만든다(RunnerReportService.reportCalibration). */
public interface GpuModelRepository extends JpaRepository<GpuModel, Long> {

	Optional<GpuModel> findByName(String name);
}
