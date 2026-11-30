package CAPS.CAPS_GPU_Server_Manage.privilege.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import CAPS.CAPS_GPU_Server_Manage.privilege.domain.Privilege;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "혜택. `active`는 오늘(서울) 쓸 수 있는지(끝나는 날이 지나지 않음), `members`는 받는 사람 수다.")
public record PrivilegeResponse(Long id, String name, BigDecimal monthlyCredits, LocalDate endsOn, String note, boolean active,
		long members, String createdBy, Instant createdAt) {

	public static PrivilegeResponse of(Privilege p, LocalDate today, long members) {
		return new PrivilegeResponse(p.getId(), p.getName(), p.getMonthlyCredits(), p.getEndsOn(), p.getNote(), p.activeOn(today),
				members, p.getCreatedBy() == null ? null : p.getCreatedBy().getName(), p.getCreatedAt());
	}
}
