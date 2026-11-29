package CAPS.CAPS_GPU_Server_Manage.roster.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.roster.domain.RosterEntry;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "가입 명단의 한 사람. 가입해 승인되었으면 `usedBy`(그 계정의 학번과 이름)와 `usedAt`이 있다.")
public record RosterEntryRow(Long id, String studentNo, String name, UsedBy usedBy, Instant usedAt) {

	public record UsedBy(Long id, String studentNo, String name) {
	}

	public static RosterEntryRow from(RosterEntry entry) {
		return new RosterEntryRow(entry.getId(), entry.getStudentNo(), entry.getName(),
				entry.getUsedBy() == null ? null
						: new UsedBy(entry.getUsedBy().getId(), entry.getUsedBy().getStudentNo(), entry.getUsedBy().getName()),
				entry.getUsedAt());
	}
}
