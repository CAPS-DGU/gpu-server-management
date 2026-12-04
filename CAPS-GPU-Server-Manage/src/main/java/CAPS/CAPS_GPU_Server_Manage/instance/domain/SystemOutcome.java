package CAPS.CAPS_GPU_Server_Manage.instance.domain;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * sudo를 쓰는 인스턴스의 시스템 변경 내용(홈 밖에 설치하거나 바꾼 것)에 일어난 일. Runner가 상태 보고와 함께 알린다.
 */
@Schema(description = """
		시스템 변경 내용에 일어난 일.
		시작할 때:
		- `APPLIED`: 저장해 둔 것을 넣고 시작함
		- `NONE`: 저장해 둔 것이 없어 이미지 그대로 시작함
		- `IMAGE_CHANGED`: 저장할 때와 이미지가 달라 넣지 않고 이미지 그대로 시작함
		끝날 때:
		- `SAVED`: 저장함
		- `TOO_LARGE`: 크기가 상한을 넘어 저장하지 않음. 이전에 저장한 것이 남음
		- `SYSTEM_FULL`: 시스템 디스크 한도 초과로 중지되어 저장하지 않음. 이전에 저장한 것이 남음
		- `FAILED`: 저장하지 못함. 이전에 저장한 것이 남음""")
public enum SystemOutcome {
	APPLIED, NONE, IMAGE_CHANGED, SAVED, TOO_LARGE, SYSTEM_FULL, FAILED;

	public boolean atStart() {
		return this == APPLIED || this == NONE || this == IMAGE_CHANGED;
	}
}
