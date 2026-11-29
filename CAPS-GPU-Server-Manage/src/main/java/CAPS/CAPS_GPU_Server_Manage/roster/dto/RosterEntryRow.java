package CAPS.CAPS_GPU_Server_Manage.roster.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.roster.domain.RosterEntry;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		가입 명단의 한 사람. 가입해 승인되었으면 `usedBy`(그 계정의 학번과 이름)와 `usedAt`이 있다.
		가입한 사람은 `usage`에 지금 활성 인스턴스 수, 명단을 만든 뒤 시작한 인스턴스의 실행 시간(시간), 쓴 크레딧이 있다.""")
public record RosterEntryRow(Long id, String studentNo, String name, UsedBy usedBy, Instant usedAt, Usage usage) {

	public record Usage(int activeInstances, double hours, java.math.BigDecimal credits) {
	}

	public record UsedBy(Long id, String studentNo, String name) {
	}

	public static RosterEntryRow from(RosterEntry entry, Usage usage) {
		return new RosterEntryRow(entry.getId(), entry.getStudentNo(), entry.getName(),
				entry.getUsedBy() == null ? null
						: new UsedBy(entry.getUsedBy().getId(), entry.getUsedBy().getStudentNo(), entry.getUsedBy().getName()),
				entry.getUsedAt(), usage);
	}
}
