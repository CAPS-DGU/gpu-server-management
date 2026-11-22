package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * POST /instances 요청. imageId를 비우면 기본 이미지를 사용한다.
 * name을 비우면 기본 인스턴스(접속 이름이 학번)이고, 입력하면 접속 이름이 학번-이름이 된다.
 * 종료된 인스턴스의 이름을 다시 사용하면 홈 디렉터리도 이어받는다.
 */
public record CreateInstanceRequest(
		@NotNull(message = "티어를 선택해 주세요.") Long tierId,
		Long imageId,
		@Pattern(regexp = "^[a-z0-9]{1,12}$", message = "영소문자와 숫자 1~12자여야 합니다.") String name) {
}
