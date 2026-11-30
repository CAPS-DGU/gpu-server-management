package CAPS.CAPS_GPU_Server_Manage.outage.dto;

import java.time.Instant;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.outage.domain.OutageCause;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		사용자가 서비스를 쓸 수 없었던 일 하나. `kind`가 `SERVER`면 GPU 서버 한 대의 보고 끊김, `BACKEND`면 백엔드가 멈춰 있던 시간(배포, 재시작, 장애)이다.
		`id`는 `server-<번호>` 또는 `backend-<번호>`다. `endedAt`이 `null`이면 진행 중이다. `cause`는 끝날 때 정해지며 진행 중이면 `null`이다.
		`alsoSilent`는 같은 때(1분 안)에 보고가 끊긴 다른 서버의 이름이다(여럿이면 공용 연결 문제일 가능성이 크다).
		`instances`는 끊길 때 그 서버에 있던 인스턴스이고, `survived`는 서버가 돌아온 뒤에도 계속 실행됐는지다(진행 중이면 `null`).
		`chargingPaused`는 그동안 과금하지 않았는지, `cleanShutdown`은 백엔드가 정상 종료한 뒤의 재시작인지다(`BACKEND`만).""")
public record IncidentResponse(String id, IncidentKind kind, NodeRef node, Instant startedAt, Instant endedAt,
		long durationSeconds, OutageCause cause, List<String> alsoSilent, List<AffectedInstance> instances,
		boolean chargingPaused, Boolean cleanShutdown, Instant acknowledgedAt) {

	@Schema(enumAsRef = true, description = "`SERVER`: GPU 서버의 보고 끊김, `BACKEND`: 백엔드가 멈춰 있던 시간")
	public enum IncidentKind {
		SERVER,
		BACKEND
	}

	public record NodeRef(Long id, String name) {
	}

	@Schema(name = "IncidentInstance")
	public record AffectedInstance(Long id, String name, String sshUsername, Owner user, InstanceStatus status,
			Boolean survived) {
	}

	@Schema(name = "IncidentOwner")
	public record Owner(Long id, String studentNo, String name) {
	}
}
