package CAPS.CAPS_GPU_Server_Manage.user.service;

import java.time.Clock;
import java.time.Instant;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.auth.service.LoginSessionService;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.EndReason;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceTransition;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 계정을 휴면으로 바꾸거나 다시 활성화한다. 관리자의 사용자 수정과 명단 일괄 처리가 함께 쓴다.
 * 휴면으로 바꾸면 실행 중인 인스턴스를 중지하고 로그인 세션을 지운다. 홈의 파일은 그대로 둔다(보관 기간은 홈 보관 설정을 따른다).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountStatusService {

	static final String DORMANT_MESSAGE = "계정이 휴면으로 바뀌어 중지했습니다. 홈의 파일은 그대로 있습니다.";

	private final InstanceRepository instanceRepository;
	private final InstanceService instanceService;
	private final LoginSessionService loginSessionService;
	private final Clock clock;

	/** user는 호출하는 쪽이 잠가 둔 행이다 */
	@Transactional
	public void makeDormant(User user, String reason) {
		Instant now = clock.instant();
		user.makeDormant(reason, now);
		for (Instance instance : instanceRepository.findByUserIdAndStatusIn(user.getId(), CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus.ACTIVE)) {
			instanceService.transit(instance.getId(), InstanceTransition.stopping(EndReason.ADMIN_STOP, DORMANT_MESSAGE));
			log.info("휴면 계정의 인스턴스 중지 instanceId={} userId={}", instance.getId(), user.getId());
		}
		loginSessionService.revokeOthers(user.getId(), null);
		log.info("계정 휴면 userId={} reason={}", user.getId(), reason);
	}

	@Transactional
	public void activate(User user) {
		user.activate();
		log.info("계정 활성화 userId={}", user.getId());
	}
}
