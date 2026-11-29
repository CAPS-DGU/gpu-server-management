package CAPS.CAPS_GPU_Server_Manage.roster.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import CAPS.CAPS_GPU_Server_Manage.lab.dto.LabRef;
import CAPS.CAPS_GPU_Server_Manage.roster.domain.Roster;
import CAPS.CAPS_GPU_Server_Manage.user.domain.Role;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		가입 명단. `entries`는 명단의 사람 수, `used`는 그중 가입해 승인된 수, `waiting`은 지금 승인 대기 중이면서 이 명단과 맞는 계정 수다
		(명단을 올리기 전에 가입한 사람들 — `POST /api/v1/admin/rosters/{id}/approve-waiting`으로 한 번에 승인한다).
		`active`는 오늘 자동 승인에 쓰이는지(기한 안인지)다.""")
public record RosterResponse(Long id, String name, String note, Role role, LabRef lab, BigDecimal startingCredits,
		LocalDate validUntil, LocalDate accessUntil, boolean active, long entries, long used, long waiting, String createdBy, Instant createdAt) {

	public static RosterResponse of(Roster roster, boolean active, long entries, long used, long waiting) {
		return new RosterResponse(roster.getId(), roster.getName(), roster.getNote(), roster.getRole(),
				LabRef.from(roster.getLab()), roster.getStartingCredits(), roster.getValidUntil(), roster.getAccessUntil(), active, entries, used,
				waiting, roster.getCreatedBy() == null ? null : roster.getCreatedBy().getName(), roster.getCreatedAt());
	}
}
