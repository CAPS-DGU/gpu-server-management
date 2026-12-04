package CAPS.CAPS_GPU_Server_Manage.instance.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.util.List;

/** null은 "보내지 않음"이다. 메모는 빈 문자열을, 자동 중지는 0을 보내 없앤다. 키 선택은 allSshKeys=true로 없앤다. */
@Schema(description = """
		인스턴스 설정 수정. 본문에 넣은 필드만 바꾼다. 실행 중에도 바꿀 수 있다.
		`memo`는 200자 이하이며 빈 문자열을 보내면 지운다. `autoStopHours`는 1~720이며 0을 보내면 끈다.
		선택지에 실행 시간 제한이 있으면 그 값 이하여야 하고, 실행 중이면 이미 실행한 시간보다 길어야 한다.
		`sshKeyIds`를 보내면 그 키로만 접속할 수 있다(내 키여야 하고 하나 이상이어야 한다). `allSshKeys`를 `true`로 보내면 계정의 모든 키로 되돌린다.
		둘 다 실행 중에도 바꿀 수 있고 몇 초 안에 적용된다. `jupyter`는 다음에 시작할 때 JupyterLab을 켤지이며, 인스턴스를 중지한 뒤에만 바꿀 수 있다.
		`payPersonal`은 연구실 크레딧을 쓸 수 있어도 내 크레딧에서 낼지이며, 언제든 바꿀 수 있고 다음에 시작할 때 적용된다.
		`imageId`는 다음에 시작할 때 쓸 소프트웨어 이미지이며, 인스턴스를 중지한 뒤에만 바꿀 수 있다. 제공 중인 이미지여야 한다.
		마지막으로 실행한 이미지를 보내면 선택을 없앤다.
		`env`는 다음에 시작할 때 인스턴스에 넣을 환경 변수 전체이며(보낸 목록으로 바꾼다, 빈 배열이면 모두 지운다), 인스턴스를 중지한 뒤에만 바꿀 수 있다.
		32개까지이고, 이름은 영문자나 밑줄로 시작해 영문자·숫자·밑줄만 쓰며 64자 이하, 값은 1000자 이하이고 줄바꿈과 큰따옴표를 쓸 수 없다.
		플랫폼이 정하는 이름(`PATH`, `HOME`, `LD_`·`NVIDIA_`·`CUDA_DEVICE_`로 시작하는 이름 등)은 쓸 수 없다.
		`resetSystem`을 `true`로 보내면 시스템 초기화를 요청한다: 다음에 시작할 때 sudo로 홈 밖에 설치하거나 바꾼 것을 지우고 이미지 그대로 시작한다.
		홈의 파일은 그대로다. 시작하기 전에 `false`를 보내면 취소한다. 시스템을 보존하지 않는 인스턴스에는 쓸 수 없다(409).""")
public record UpdateInstanceSettingsRequest(
		@Size(max = 200, message = "메모는 200자 이하여야 합니다.") String memo,
		Boolean deleteProtected,
		@Min(value = 0, message = "자동 중지 시간은 0 이상이어야 합니다.")
		@Max(value = 720, message = "자동 중지 시간은 720시간(30일) 이하여야 합니다.") Integer autoStopHours,
		Boolean jupyter,
		Long imageId,
		@Size(max = 32, message = "환경 변수는 32개까지 넣을 수 있습니다.") List<InstanceSettings.EnvVar> env,
		Boolean resetSystem,
		Boolean allSshKeys,
		@Size(max = 50, message = "SSH 키는 50개까지 고를 수 있습니다.") List<Long> sshKeyIds,
		Boolean payPersonal) {
}
