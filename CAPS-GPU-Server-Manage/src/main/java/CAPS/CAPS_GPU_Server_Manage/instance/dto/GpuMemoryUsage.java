package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		인스턴스의 GPU 메모리 사용량(MiB). 컨테이너 안의 값이 아니라 장비의 Runner가 호스트 NVML로 잰 값이고, 하트비트(5초)마다 갱신된다.
		`peakMib`는 실행을 시작한 뒤의 최댓값이다. `reportedAt`은 마지막으로 보고된 시각이다.
		매우 짧게 잡았다 놓은 메모리는 측정 간격 사이에 지나가 최댓값에 잡히지 않을 수 있다.""")
public record GpuMemoryUsage(Integer usedMib, Integer peakMib, Instant reportedAt) {

	/** 한 번도 보고되지 않았으면 null */
	public static GpuMemoryUsage of(Instance instance) {
		if (instance.getUsageReportedAt() == null) {
			return null;
		}
		return new GpuMemoryUsage(instance.getVramUsedMib(), instance.getVramPeakMib(), instance.getUsageReportedAt());
	}
}
