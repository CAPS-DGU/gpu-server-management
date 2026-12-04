package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceSetting;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		인스턴스 설정. 접속 이름마다 하나이고, 같은 이름으로 다시 시작해도 이어진다.
		`memo`는 메모이며 없으면 `null`이다. `deleteProtected`는 삭제 방지이며, 켜져 있으면 소유자가 인스턴스와 홈을 지울 수 없다.
		`autoStopHours`는 실행을 시작한 뒤 자동으로 중지하기까지의 시간이며 꺼져 있으면 `null`이다.
		`runTimeLimitHours`는 이 인스턴스의 선택지에 정해진 실행 시간 제한이며 없으면 `null`이다. 자동 중지 시간은 이 값 이하로만 정할 수 있다.
		`jupyter`는 다음에 시작할 때 JupyterLab을 켤지다. 기본 패키지가 없는 이미지에는 JupyterLab이 없어 이 값과 관계없이 켜지지 않는다.
		`sshKeyIds`는 이 인스턴스에 접속할 수 있게 고른 SSH 키이며, `null`이면 계정의 모든 키로 접속할 수 있다.""")
public record InstanceSettings(String memo, boolean deleteProtected, Integer autoStopHours, Integer runTimeLimitHours,
		boolean jupyter, List<Long> sshKeyIds) {

	public static InstanceSettings of(InstanceSetting setting, Integer runTimeLimitHours) {
		return setting == null ? new InstanceSettings(null, false, null, runTimeLimitHours, true, null)
				: new InstanceSettings(setting.getMemo(), setting.isDeleteProtected(), setting.getAutoStopHours(),
						runTimeLimitHours, setting.isJupyter(),
						setting.isRestrictKeys() ? setting.getKeyIds().stream().sorted().toList() : null);
	}
}
