package CAPS.CAPS_GPU_Server_Manage.instance.service;

import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Service;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.outage.service.OutageService;
import CAPS.CAPS_GPU_Server_Manage.setting.service.SettingService;
import lombok.RequiredArgsConstructor;

/**
 * 실행 시간 상한. 카드를 나눠 쓰는 선택지(SLICE)의 인스턴스만 해당하고, 카드를 통째로 쓰는 선택지(WHOLE)는 상한이 없다(정상원 결정, 2026-11-30).
 * 실행 시간에는 서버의 보고가 끊겨 과금하지 않은 시간을 넣지 않는다(쓸 수 없던 시간).
 */
@Service
@RequiredArgsConstructor
public class RunTimeLimitService {

	private final SettingService settingService;
	private final OutageService outageService;

	/** 저절로 중지될 시각. 상한이 없으면(꺼짐, 카드 한 장 사양, 실행 전, 끝남) null */
	public Instant stopsAt(Instance instance, Instant now) {
		Duration limit = settingService.runTimeLimit();
		if (limit == null || instance.getStartedAt() == null || instance.getEndedAt() != null
				|| instance.getStatus() != InstanceStatus.RUNNING || !sharesCard(instance)) {
			return null;
		}
		long unbilled = outageService.unbilledSeconds(instance.getGpu().getNode().getId(), instance.getStartedAt(), now);
		return instance.getStartedAt().plus(limit).plusSeconds(unbilled);
	}

	/** 카드를 나눠 쓰는 인스턴스인가 */
	boolean sharesCard(Instance instance) {
		return instance.getGpu() != null && !instance.getTier().isWhole();
	}
}
