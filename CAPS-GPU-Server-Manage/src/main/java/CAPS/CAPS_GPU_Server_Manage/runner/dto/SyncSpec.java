package CAPS.CAPS_GPU_Server_Manage.runner.dto;

import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		인스턴스 사양. `image`는 이미지 주소, `calibrationImage`는 배치와 메모리 계산에 쓸 보정 결과의 이미지 주소다(없으면 `image`의 보정 결과를 쓴다).
		 `usableMib`는 사용자에게 약속한 가용 크기다(카드를 통째로 쓰면 카드 한 장에 적힌 메모리의 하한).
		`whole`이면 카드를 통째로 쓰며 `cardCount`장의 빈 카드가 필요하다. 이때 메모리 제한값은 배치 보고의 응답(`vramLimitMib`)을 쓴다.
		`vramLimitMib`(GPU 메모리 제한값)와 `computeLimitPct`(연산 상한)는 배치 보고 때 백엔드가 기록한 값이며 배치 전에는 `null`이다. Runner가 컨테이너를 다시 만들 때는 두 값을 그대로 사용한다.
		`computeLimitPct`는 1~99일 때만 적용하고 `null`이나 100이면 적용하지 않는다. `env`에는 Jupyter 토큰(`JUPYTER_TOKEN`)이 들어 있다.
		`notebook`이 있으면 Runner는 컨테이너에서 JupyterLab을 `notebook.basePath` 경로로 띄우고, 노트북 터널 포트로 두 번째 역방향 터널을 연다.
		노트북을 켜지 않은 인스턴스이거나 서버에 노트북 기능을 설정하지 않았으면 없다.""")
public record SyncSpec(String sshUsername, SpecUser user, String image, String calibrationImage, Long tierId, int usableMib,
		boolean whole,
		int cardCount,
		Integer vramLimitMib, Integer computeLimitPct, int diskQuotaGb, Map<String, String> env, Home home,
		Notebook notebook) {

	/** 노트북 프록시가 이 인스턴스의 JupyterLab을 보여 주는 경로(예: /i/42/) */
	@Schema(name = "SyncNotebook")
	public record Notebook(String basePath) {
	}

	/**
	 * 인스턴스의 홈. NAS에 접속 이름마다 하나 있는 디스크 이미지이고, sizeGb 이상이어야 한다(Runner가 키운다).
	 * resetSystem이 true이면 Runner가 시작하기 전에 이 홈에 저장해 둔 시스템 변경 내용을 지워 이미지 그대로 시작한다.
	 */
	@Schema(name = "SyncHome")
	public record Home(String name, int sizeGb, boolean resetSystem) {
	}

	/**
	 * 인스턴스 소유자의 신원. 소속이 없으면 labId는 null이다.
	 * uid는 컨테이너 안의 리눅스 uid이고 사용자마다 고정이다(10000 + 사용자 id). 어느 장비에서 실행해도 홈 디렉터리 파일의 소유자가 같다.
	 */
	public record SpecUser(Long userId, String studentNo, Long labId, int uid) {
	}
}
