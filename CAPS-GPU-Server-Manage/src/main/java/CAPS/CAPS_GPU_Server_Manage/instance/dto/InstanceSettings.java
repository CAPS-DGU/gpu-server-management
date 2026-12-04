package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import java.time.Instant;
import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceSetting;
import CAPS.CAPS_GPU_Server_Manage.storage.domain.HomeVolume;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		인스턴스 설정. 접속 이름마다 하나이고, 같은 이름으로 다시 시작해도 이어진다.
		`memo`는 메모이며 없으면 `null`이다. `deleteProtected`는 삭제 방지이며, 켜져 있으면 소유자가 인스턴스와 홈을 지울 수 없다.
		`autoStopHours`는 실행을 시작한 뒤 자동으로 중지하기까지의 시간이며 꺼져 있으면 `null`이다.
		`runTimeLimitHours`는 이 인스턴스의 선택지에 정해진 실행 시간 제한이며 없으면 `null`이다. 자동 중지 시간은 이 값 이하로만 정할 수 있다.
		`jupyter`는 다음에 시작할 때 JupyterLab을 켤지다. 기본 패키지가 없는 이미지에는 JupyterLab이 없어 이 값과 관계없이 켜지지 않는다.
		`sshKeyIds`는 이 인스턴스에 접속할 수 있게 고른 SSH 키이며, `null`이면 계정의 모든 키로 접속할 수 있다.
		`imageId`는 다음에 시작할 때 쓰도록 고른 소프트웨어 이미지이며, 고르지 않았으면 `null`이다(마지막으로 실행한 이미지 그대로).
		`env`는 다음에 시작할 때 인스턴스에 넣을 환경 변수이며 이름순이다. 없으면 빈 배열이다.
		`system`은 sudo로 홈 밖에 설치하거나 바꾼 것(시스템 변경 내용)의 보존 상태이며, GPU 서버가 이 인스턴스의 시스템을 보존하지 않으면 `null`이다.""")
public record InstanceSettings(String memo, boolean deleteProtected, Integer autoStopHours, Integer runTimeLimitHours,
		boolean jupyter, List<Long> sshKeyIds, Long imageId, List<EnvVar> env, boolean payPersonal, SavedSystem system) {

	@Schema(description = "환경 변수 하나. `name`은 영문자나 밑줄로 시작하고 영문자, 숫자, 밑줄만 쓴다.")
	public record EnvVar(String name, String value) {
	}

	@Schema(description = """
			시스템 변경 내용의 보존 상태. `savedBytes`와 `savedAt`은 마지막으로 저장한 크기(바이트)와 시각이며 저장한 것이 없으면 `null`이다.
			`resetRequested`는 시스템 초기화를 요청해 두었는지이며, 켜져 있으면 다음에 시작할 때 저장한 것을 지우고 이미지 그대로 시작한다.""")
	public record SavedSystem(Long savedBytes, Instant savedAt, boolean resetRequested) {

		static SavedSystem of(HomeVolume home) {
			return home == null || !home.isSystemKept() ? null
					: new SavedSystem(home.getSystemBytes(), home.getSystemSavedAt(), home.isSystemReset());
		}
	}

	public static InstanceSettings of(InstanceSetting setting, Integer runTimeLimitHours, HomeVolume home) {
		SavedSystem system = SavedSystem.of(home);
		return setting == null ? new InstanceSettings(null, false, null, runTimeLimitHours, true, null, null, List.of(), false, system)
				: new InstanceSettings(setting.getMemo(), setting.isDeleteProtected(), setting.getAutoStopHours(),
						runTimeLimitHours, setting.isJupyter(),
						setting.isRestrictKeys() ? setting.getKeyIds().stream().sorted().toList() : null, setting.getImageId(),
						setting.getEnv().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
								.map(entry -> new EnvVar(entry.getKey(), entry.getValue())).toList(),
						setting.isPayPersonal(), system);
	}
}
