package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

@Schema(description = """
		인스턴스 생성 요청. `imageId`를 생략하면 기본 이미지를 사용한다.
		`name`(영문 소문자와 숫자 1~12자)을 생략하면 접속 이름이 학번인 기본 인스턴스가 되고, 입력하면 접속 이름이 `학번-이름`이 된다. 빈 문자열은 생략한 것으로 처리한다.
		끝난 인스턴스의 이름을 다시 사용하면 홈 디렉터리를 이어받는다.""")
public record CreateInstanceRequest(
		@NotNull(message = "티어를 선택해 주세요.") Long tierId,
		Long imageId,
		@Pattern(regexp = "^[a-z0-9]{1,12}$", message = "영소문자와 숫자 1~12자여야 합니다.") String name,
		@io.swagger.v3.oas.annotations.media.Schema(description = """
				사용분을 누가 내는지. 보내면 이 이름의 인스턴스 설정(`payPersonal`)으로 남아 다시 시작할 때도 같다.
				보내지 않으면 그 설정대로 한다: 설정이 없으면 소속 연구실에 주 크레딧이 있을 때는 연구실이, 아니면 자신이 낸다.""") CAPS.CAPS_GPU_Server_Manage.credit.domain.Payer payer,
		@io.swagger.v3.oas.annotations.media.Schema(description = "`true`이면 `payer`를 이번 실행에만 적용하고 설정은 바꾸지 않는다(연구실 크레딧을 다 써서 이번만 자신이 낼 때)") Boolean payerOnce) {

	/** 빈 문자열이나 공백만 있는 이름은 보내지 않은 것으로 처리한다. 화면의 빈 입력란이 빈 문자열로 전송되어도 기본 인스턴스를 만들 수 있다 */
	public CreateInstanceRequest {
		name = name == null || name.isBlank() ? null : name;
	}
}
