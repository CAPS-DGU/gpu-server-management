package CAPS.CAPS_GPU_Server_Manage.runner.service;

import org.springframework.stereotype.Service;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.SyncResponse;

/**
 * Runner에게 주는 기대 상태(API 명세서 8.2). Runner가 2초마다 가져가 실제와 비교한다.
 * 지금은 껍데기다. 주소와 인증, 응답의 모양만 있고 내용은 아직 만들지 않는다.
 */
@Service
public class RunnerSyncService {

	/**
	 * 장비 목록과 활성 인스턴스의 기대 상태를 통째로 준다. 구현할 때 할 일:
	 * - 등록된 장비(등록 대기 제외)와 카드, 카드를 나눈 결과(티어별 자리 수)를 자리 쿼리 하나로 읽는다
	 * - 활성 인스턴스를 그 사용자·티어·이미지와 조인 한 번으로 읽는다
	 * - 그 인스턴스 소유자들의 SSH 공개 키를 사용자 id 묶음으로 한 번에 읽는다
	 * - 모델별 상수(손실, 여유분)와 활성 이미지의 참조를 각각 한 번 읽는다
	 * - desired는 STOPPING이면 STOPPED, 그 밖의 활성 상태는 RUNNING으로 적는다
	 * - spec의 vramLimitMib와 computeLimitPct는 인스턴스에 적어 둔 값을 그대로 준다(배치 전에는 null)
	 * 쿼리 수가 장비나 인스턴스 수에 따라 늘지 않게 한다.
	 */
	public SyncResponse sync() {
		throw new ApiException(ErrorCode.NOT_IMPLEMENTED);
	}
}
