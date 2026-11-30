package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import CAPS.CAPS_GPU_Server_Manage.tier.domain.ComputeMode;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.TierColor;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		관리자 API의 티어 응답. `usableMib`는 인스턴스가 사용할 수 있는 GPU 메모리(MiB), `creditPerHour`는 시간당 요율, `activeInstances`는 이 티어의 활성 인스턴스 수다.
		`practice`가 `true`이면 수강생이 선택할 수 있는 실습 티어다.
		`gpus`는 이 티어의 자리를 지정한 카드를 모델별로 묶은 것이다. `match`는 목록을 조회할 때 `gpuId`를 지정한 경우에만 포함한다.
		`grades`는 이 크기를 둘 수 있는 카드 등급이며 빈 배열이면 어느 카드에나 둘 수 있다.""")
public record AdminTierResponse(Long id, String name, TierColor color, int usableMib, ComputeMode computeMode,
		int diskQuotaGb, BigDecimal creditPerHour, boolean practice, boolean enabled, long activeInstances,
		List<TierGpuShare> gpus, @JsonInclude(JsonInclude.Include.NON_NULL) TierMatch match,
		List<CAPS.CAPS_GPU_Server_Manage.node.dto.GpuModelRef.GradeRef> grades) {

	public static AdminTierResponse of(Tier tier, long activeInstances, List<TierGpuShare> gpus, TierMatch match) {
		return new AdminTierResponse(tier.getId(), tier.getName(), tier.getColor(), tier.getUsableMib(),
				tier.getComputeMode(), tier.getDiskQuotaGb(), tier.getCreditPerHour(), tier.isPractice(),
				tier.isEnabled(), activeInstances, gpus, match,
				tier.getGrades().stream()
						.sorted(java.util.Comparator.comparingInt(CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade::getRank))
						.map(g -> new CAPS.CAPS_GPU_Server_Manage.node.dto.GpuModelRef.GradeRef(g.getId(), g.getName(), g.getRank()))
						.toList());
	}
}
