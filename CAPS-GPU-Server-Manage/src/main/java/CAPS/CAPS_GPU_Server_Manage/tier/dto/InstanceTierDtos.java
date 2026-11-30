package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import java.math.BigDecimal;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.node.dto.GpuModelRef;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 인스턴스 티어 API의 요청과 응답(관리자) */
public final class InstanceTierDtos {

	private InstanceTierDtos() {
	}

	@Schema(name = "InstanceTierRequest", description = """
			인스턴스 티어 만들기와 수정. `rank`는 높을수록 좋은 카드이며 화면의 순서다. `description`은 사용자에게 보이는 설명이다.
			`creditPerGibHour`는 GiB·시간당 요율이며 바꾸면 이 티어의 선택지 요율이 함께 바뀐다(이미 만든 인스턴스는 그대로).
			`offered`가 `false`이면 생성 화면에서 흐리게 보이고 고를 수 없다.
			`modelRules`는 카드 모델 이름 일부를 쉼표로 나눈 것이다(예: "RTX 30"). 관리자가 직접 정하지 않은 모델은 순위가 낮은 티어의 규칙부터 맞춰 티어가 정해진다.""")
	public record InstanceTierRequest(
			@NotBlank(message = "이름을 입력해 주세요.") @Size(max = 30, message = "이름은 30자까지 입력할 수 있습니다.") String name,
			@NotNull(message = "순위를 입력해 주세요.") @Min(value = 0, message = "순위는 0 이상입니다.") @Max(value = 100, message = "순위는 100 이하입니다.") Integer rank,
			@Size(max = 300, message = "설명은 300자까지 입력할 수 있습니다.") String description,
			@NotNull(message = "요율을 입력해 주세요.")
			@DecimalMin(value = "0", message = "요율은 0 이상이어야 합니다.")
			@Digits(integer = 5, fraction = 3, message = "요율은 소수 셋째 자리까지 입력해 주세요.") BigDecimal creditPerGibHour,
			Boolean offered,
			@Size(max = 500, message = "규칙은 500자까지 입력할 수 있습니다.") String modelRules) {
	}

	@Schema(name = "InstanceTierResponse", description = """
			인스턴스 티어. `models`는 이 티어에 든 카드 모델, `options`는 VRAM 선택지(꺼진 것 포함),
			`cards`는 이 티어의 등록된 카드 수, `cardsInService`는 그중 운영 중인 장비의 카드 수다.""")
	public record InstanceTierResponse(Long id, String name, int rank, String description, BigDecimal creditPerGibHour,
			boolean offered, String modelRules, List<TierModel> models, List<AdminTierResponse> options, int cards,
			int cardsInService) {
	}

	@Schema(name = "InstanceTierModel", description = "티어에 든 카드 모델. `manual`이면 관리자가 직접 정한 것이고, 아니면 이름 규칙으로 정해진 것이다.")
	public record TierModel(Long id, String name, int nominalGib, boolean manual, long cards) {
	}

	@Schema(name = "GpuModelRow", description = """
			카드 모델. `grade`는 인스턴스 티어이며 `null`이면 이 모델의 카드에는 인스턴스를 놓지 않는다. `manual`이면 관리자가 직접 정한 티어다.
			`ruleGrade`는 이름 규칙이 정하는 티어다. `nominalGib`는 카드에 적힌 메모리(GB), `cards`는 등록된 카드 수다.""")
	public record ModelRow(Long id, String name, int vramMib, int nominalGib, int lossMib, int marginMib,
			GpuModelRef.GradeRef grade, boolean manual, GpuModelRef.GradeRef ruleGrade, long cards) {
	}

	@Schema(name = "GpuModelTierRequest", description = """
			카드 모델의 인스턴스 티어. `auto`가 `true`이면 이름 규칙을 따른다(`gradeId`는 무시). 아니면 `gradeId`로 정하고, `null`이면 티어 없음이다.""")
	public record ModelTierRequest(Long gradeId, Boolean auto) {
	}
}
