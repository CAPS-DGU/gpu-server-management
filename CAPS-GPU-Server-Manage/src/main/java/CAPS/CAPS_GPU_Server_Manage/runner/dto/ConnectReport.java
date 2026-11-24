package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.global.request.TextRules;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = """
		GPU 서버 연결 보고. GPU 서버에서 실행하는 설치 프로그램이 서버를 백엔드에 알린다.
		`machineId`는 서버를 식별하는 값이며 같은 서버는 항상 같은 값을 보낸다. `hostname`은 등록 대기 장비의 초기 이름이 되고, `address`는 서버의 교내 주소다.
		드라이버 버전과 CPU, RAM, 디스크는 알 수 있으면 보낸다.""")
public record ConnectReport(
		@NotNull(message = "machineId를 보내 주세요.")
		@Size(max = 64, message = "machineId는 64자까지 보낼 수 있습니다.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "machineId를 보내 주세요.") String machineId,
		@NotNull(message = "hostname을 보내 주세요.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "hostname을 보내 주세요.") String hostname,
		@NotNull(message = "address를 보내 주세요.")
		@Pattern(regexp = TextRules.NOT_BLANK, message = "address를 보내 주세요.") String address,
		String driverVersion,
		Integer cpuCores,
		Integer ramMib,
		Integer diskGb,
		@NotNull(message = "gpus를 보내 주세요.")
		List<@NotNull(message = "빈 항목은 보낼 수 없습니다.") @Valid ConnectedGpu> gpus) {

	@Schema(description = """
			서버에 장착된 카드 하나. 측정 전이므로 카드 번호, uuid, 모델, 전체 메모리만 보낸다. 장비 화면의 카드 요약을 만드는 데 사용한다.""")
	public record ConnectedGpu(
			Integer index,
			String uuid,
			@NotNull(message = "model을 보내 주세요.")
			@Pattern(regexp = TextRules.NOT_BLANK, message = "model을 보내 주세요.") String model,
			Integer totalMib) {
	}
}
