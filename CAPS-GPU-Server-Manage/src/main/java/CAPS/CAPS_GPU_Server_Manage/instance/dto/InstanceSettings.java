package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceSetting;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		인스턴스 설정. 접속 이름마다 하나이고, 같은 이름으로 다시 시작해도 이어진다.
		`memo`는 메모이며 없으면 `null`이다. `deleteProtected`는 삭제 방지이며, 켜져 있으면 소유자가 인스턴스와 홈을 지울 수 없다.
		`autoStopHours`는 실행을 시작한 뒤 자동으로 중지하기까지의 시간이며 꺼져 있으면 `null`이다.
		`runTimeLimitHours`는 이 인스턴스의 선택지에 정해진 실행 시간 제한이며 없으면 `null`이다. 자동 중지 시간은 이 값 이하로만 정할 수 있다.""")
public record InstanceSettings(String memo, boolean deleteProtected, Integer autoStopHours, Integer runTimeLimitHours) {

	public static InstanceSettings of(InstanceSetting setting, Integer runTimeLimitHours) {
		return setting == null ? new InstanceSettings(null, false, null, runTimeLimitHours)
				: new InstanceSettings(setting.getMemo(), setting.isDeleteProtected(), setting.getAutoStopHours(),
						runTimeLimitHours);
	}
}
