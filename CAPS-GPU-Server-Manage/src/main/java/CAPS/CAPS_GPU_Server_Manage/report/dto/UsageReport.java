package CAPS.CAPS_GPU_Server_Manage.report.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		기간 사용 보고서의 원자료. 관리자 콘솔이 연구실, 반(명단), 사용자, 장비, 티어별로 묶어 보여 주고 CSV로 내려받는다.
		기간은 서울 시간 `from` 00:00부터 `to` 다음 날 00:00까지이며, 아직 지나지 않은 부분은 지금까지만 센다(`periodEnd`).""")
public record UsageReport(
		LocalDate from,
		LocalDate to,
		@Schema(description = "기간의 시작 시각") Instant periodStart,
		@Schema(description = "기간의 끝 시각. 기간이 아직 끝나지 않았으면 지금") Instant periodEnd,
		@Schema(description = "만든 시각") Instant generatedAt,
		@Schema(description = "기간과 실행 시간이 겹치는 인스턴스. 인스턴스 id순") List<InstanceUsage> instances,
		@Schema(description = "운영 중이거나 비우는 중인 장비의 카드. 지난 상태 변경 이력은 없으므로 지금 자리를 내주는 카드만 용량으로 센다")
		List<GpuCapacity> gpus,
		@Schema(description = "기간에 요청했지만 Runner가 빈 자리가 없어 시작하지 못한(거절됨) 인스턴스 수, 티어별. 화면은 자리가 없으면 생성 요청을 막으므로 실제 수요보다 적다")
		List<NotStarted> notStarted) {

	public record Ref(Long id, String name) {
	}

	@Schema(description = "인스턴스의 주인. `privilege`는 이 계정이 속한 혜택(수업, 연구과제 등, 여럿이면 주간 크레딧이 가장 큰 것)")
	public record UserRef(Long id, String studentNo, String name, Ref lab, Ref privilege) {
	}

	@Schema(description = """
			인스턴스 하나의 기간 안 사용량. `seconds`는 기간 안에서 실행된 시간, `credits`는 그 시간에 해당하는 크레딧(시간당 요금 × 시간, 소수 둘째 자리).
			`debitMib`는 카드의 풀에서 차지한 양(메모리 제한값 + 카드 모델의 여유분)이고, 카드 한 장 기준 사용량(GPU 시간)은 `debitMib / poolMib × 시간`이다.""")
	public record InstanceUsage(
			Long id,
			String name,
			String sshUsername,
			InstanceStatus status,
			UserRef user,
			Ref tier,
			@Schema(description = "실행한 장비. 배치되지 않았으면 null") Ref server,
			@Schema(description = "장비의 소유 연구실") Ref serverLab,
			@Schema(description = "실행한 카드") Long gpuId,
			@Schema(description = "카드의 풀") Integer poolMib,
			int debitMib,
			int usableMib,
			Instant startedAt,
			Instant endedAt,
			long seconds,
			BigDecimal credits) {
	}

	@Schema(description = """
			카드 하나의 기간 안 용량. `seconds`는 기간 중 카드가 등록되어 있던 시간, `offlineSeconds`는 그중 장비의 보고가 끊겼던 시간
			(NODE_OFFLINE 이벤트의 마지막 보고 시각부터 NODE_ONLINE까지).""")
	public record GpuCapacity(
			Long id,
			String model,
			int deviceIndex,
			int poolMib,
			Ref server,
			Ref serverLab,
			long seconds,
			long offlineSeconds) {
	}

	public record NotStarted(Ref tier, long count) {
	}
}
