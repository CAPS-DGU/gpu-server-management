package CAPS.CAPS_GPU_Server_Manage.storage.dto;

import java.time.Instant;

import CAPS.CAPS_GPU_Server_Manage.storage.domain.HomeVolume;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		사용자 홈. `name`은 접속 이름이고, 같은 이름으로 인스턴스를 만들면 이 홈을 이어받는다.
		`sizeGb`는 홈의 크기(디스크 할당량), `usedMib`와 `totalMib`는 인스턴스가 실행 중일 때 Runner가 잰 사용량이다(한 번도 재지 않았으면 `null`).
		`inUse`는 이 홈을 쓰는 활성 인스턴스가 있는지, `deleteRequestedAt`은 삭제를 요청한 시각이며 요청이 없으면 `null`이다.
		`expiresAt`은 보존 기간이 끝나 삭제 요청이 자동으로 되는 시각이다.
		`deleteProtected`는 인스턴스 설정의 삭제 방지가 켜져 있는지, `instanceId`는 이 이름으로 가장 최근에 만든 인스턴스이며 없으면 `null`이다.
		관리자 API의 `owner`는 계정이 삭제되어 지워지기를 기다리는 홈에서는 `null`이다.""")
public record HomeResponse(String name, int sizeGb, Integer usedMib, Integer totalMib, Instant lastUsedAt,
		boolean inUse, Instant deleteRequestedAt, Instant expiresAt, boolean deleteProtected, Long instanceId, Owner owner) {

	@Schema(name = "HomeOwner", description = "홈의 소유자. 관리자 API에만 포함한다")
	public record Owner(Long id, String studentNo, String name) {
	}

	public static HomeResponse of(HomeVolume home, boolean inUse, Instant expiresAt, boolean deleteProtected, Long instanceId,
			boolean withOwner) {
		Owner owner = withOwner && home.getUser() != null
				? new Owner(home.getUser().getId(), home.getUser().getStudentNo(), home.getUser().getName())
				: null;
		return new HomeResponse(home.getSshUsername(), home.getSizeGb(), home.getUsedMib(), home.getTotalMib(),
				home.getLastUsedAt(), inUse, home.getDeleteRequestedAt(), expiresAt, deleteProtected, instanceId, owner);
	}
}
