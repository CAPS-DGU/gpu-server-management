package CAPS.CAPS_GPU_Server_Manage.instance.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.response.PageResponse;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.AdminInstanceRow;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceConnection;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceDetail;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceScope;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSearchCondition;
import CAPS.CAPS_GPU_Server_Manage.instance.dto.InstanceSummary;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.outage.service.OutageService;
import lombok.RequiredArgsConstructor;

/**
 * 인스턴스 조회: 내 목록, 상세, 관리자의 목록. 인스턴스를 응답 형식으로 변환하는 일도 담당한다.
 * 접속 명령과 접속 방법은 저장하지 않고 설정값(접속 주소, 접속 명령 템플릿)으로 그때그때 만든다. 실행 중일 때만 반환한다.
 */
@Service
@RequiredArgsConstructor
public class InstanceQueryService {

	private final InstanceRepository instanceRepository;
	private final AppProperties properties;
	private final Clock clock;
	private final OutageService outageService;
	private final RunTimeLimitService runTimeLimitService;
	private final InstanceSettingService settingService;

	/** 내 인스턴스 목록. 최신순이다. */
	@Transactional(readOnly = true)
	public PageResponse<InstanceSummary> listMine(Long userId, InstanceScope scope, Pageable pageable) {
		return PageResponse.from(instanceRepository.findOwned(userId, scope, pageable).map(this::toSummary));
	}

	/**
	 * 상세. 다른 사용자의 인스턴스를 요청하면 인스턴스가 없을 때와 똑같이 404를 반환한다. 관리자는 모든 인스턴스를 조회할 수 있다.
	 * 접속 방법(connection)은 소유자에게만 반환한다. 웹 도구 접속 토큰이 들어 있어, 관리자가 다른 사용자의 인스턴스를 조회할 때는 뺀다.
	 * 사유의 상세(endMessage)는 관리자에게는 항상, 소유자에게는 EndReason.messageVisibleToOwner인 사유일 때만 반환한다.
	 */
	@Transactional(readOnly = true)
	public InstanceDetail get(Long userId, boolean admin, Long instanceId) {
		return instanceRepository.findDetailById(instanceId)
				.filter(instance -> admin || instance.isOwnedBy(userId))
				.map(instance -> toDetail(instance, instance.isOwnedBy(userId), admin))
				.orElseThrow(InstanceQueryService::notFound);
	}

	/** 관리자의 인스턴스 목록. 최신순이고, 상태를 지정하지 않으면 끝난 인스턴스까지 모두 포함한다. */
	@Transactional(readOnly = true)
	public PageResponse<AdminInstanceRow> search(InstanceSearchCondition condition, Pageable pageable) {
		Instant lostBefore = clock.instant().minus(properties.instance().lostAfter());
		return PageResponse.from(instanceRepository.search(condition, pageable).map(row -> AdminInstanceRow.from(row, lostBefore)));
	}

	// ── 아래는 InstanceService가 방금 만들거나 바꾼 인스턴스를 응답으로 변환할 때도 호출한다 ──

	public InstanceSummary toSummary(Instance instance) {
		return InstanceSummary.of(instance, isRunning(instance) ? sshCommand(instance) : null, serverResponding(instance),
				lost(instance), runTimeLimitService.stopsAt(instance, clock.instant()), settingService.memo(instance.getSshUsername()),
				settingService.nextImageId(instance.getSshUsername()), settingService.paysPersonal(instance.getSshUsername()));
	}

	/** 소유자에게 반환하는 상세. 실행 중이면 접속 방법도 포함한다. */
	public InstanceDetail toDetail(Instance instance) {
		return toDetail(instance, true, false);
	}

	/** 배치된 활성 인스턴스의 GPU 서버가 제때 보고하고 있는지(장비 화면의 online과 같은 기준). 배치 전이거나 끝났으면 null */
	private Boolean serverResponding(Instance instance) {
		if (!instance.isActive() || instance.getGpu() == null) {
			return null;
		}
		return instance.getGpu().getNode().isOnline(clock.instant(), properties.node().offlineSeconds());
	}

	/** 배치된 활성 인스턴스의 서버 보고가 lostAfter(기본 10분)보다 오래 끊겼는지(연락 끊김). 배치 전이거나 끝났으면 null */
	private Boolean lost(Instance instance) {
		if (!instance.isActive() || instance.getGpu() == null) {
			return null;
		}
		Instant last = instance.getGpu().getNode().getLastHeartbeatAt();
		return last != null && last.isBefore(clock.instant().minus(properties.instance().lostAfter()));
	}

	/** 보고가 끊겨 과금하지 않은 시간(초). 끝난 인스턴스는 정산 때 남긴 값, 과금 중이면 지금까지 */
	private long unbilledSeconds(Instance instance) {
		if (instance.getEndedAt() != null || instance.getStartedAt() == null || instance.getGpu() == null) {
			return instance.getUnbilledSeconds();
		}
		return outageService.unbilledSeconds(instance.getGpu().getNode().getId(), instance.getStartedAt(), clock.instant());
	}

	/** 노트북 프록시에서 인스턴스의 JupyterLab 주소. 노트북 터널이 없으면 null */
	private String notebookUrl(Instance instance) {
		AppProperties.Notebook notebook = properties.notebook();
		return notebook.enabled() && instance.getNotebookTunnelPort() != null
				? "https://" + notebook.host() + AppProperties.Notebook.basePath(instance.getId()) : null;
	}

	private InstanceDetail toDetail(Instance instance, boolean withConnection, boolean admin) {
		String endMessage = admin || (instance.getEndReason() != null && instance.getEndReason().messageVisibleToOwner())
				? instance.getEndMessage() : null;
		InstanceConnection connection = !withConnection || !isRunning(instance) ? null
				: InstanceConnection.of(sshCommand(instance), properties.access().host(), instance.getSshUsername(),
						notebookUrl(instance));
		long unbilled = unbilledSeconds(instance);
		BigDecimal accrued = CreditMath.usage(instance.getCreditPerHour(), instance.getStartedAt(),
				instance.getEndedAt() != null ? instance.getEndedAt() : clock.instant(), unbilled);
		return InstanceDetail.of(instance, endMessage, accrued, connection, serverResponding(instance), lost(instance),
				unbilled, runTimeLimitService.stopsAt(instance, clock.instant()), withConnection ? settingService.of(instance) : null);
	}

	static ApiException notFound() {
		return new ApiException(ErrorCode.NOT_FOUND, "인스턴스를 찾을 수 없습니다.");
	}

	private static boolean isRunning(Instance instance) {
		return instance.getStatus() == InstanceStatus.RUNNING;
	}

	/** 설정값의 템플릿에 접속 이름과 접속 주소를 넣은 접속 명령 */
	private String sshCommand(Instance instance) {
		return properties.access().sshCommandTemplate()
				.replace("{username}", instance.getSshUsername())
				.replace("{host}", properties.access().host());
	}
}
