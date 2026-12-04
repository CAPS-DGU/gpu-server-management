package CAPS.CAPS_GPU_Server_Manage.node.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.node.dto.ApproveReleaseRequest;
import CAPS.CAPS_GPU_Server_Manage.node.dto.NodeUpdateSettings;
import CAPS.CAPS_GPU_Server_Manage.node.repository.NodeRepository;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.NodeUpdateReply;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.NodeUpdateReport;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.SyncResponse;
import CAPS.CAPS_GPU_Server_Manage.setting.domain.AppSetting;
import CAPS.CAPS_GPU_Server_Manage.setting.repository.AppSettingRepository;
import lombok.extern.slf4j.Slf4j;

/**
 * 장비 자동 업데이트. 장비가 비어 있고 마지막 업데이트 뒤 정한 시간이 지났으면 Runner가 시작해도 되는지 묻고,
 * 허락받은 동안에는 그 장비에 새 인스턴스를 배치하지 않는다. Runner 프로그램은 관리자가 승인한 릴리스로만 바꾼다.
 * 백엔드는 릴리스를 내려받지 않는다. 승인할 때 받은 주소와 SHA-256을 Runner에게 전하고 Runner가 비교한다.
 */
@Slf4j
@Service
public class NodeUpdateService {

	static final String INTERVAL_HOURS = "node-update-interval-hours";
	static final String APPROVED_VERSION = "runner-approved-version";
	static final String APPROVED_URL = "runner-approved-url";
	static final String APPROVED_SHA256 = "runner-approved-sha256";
	static final int DEFAULT_INTERVAL_HOURS = 72;

	private final AppSettingRepository settings;
	private final NodeRepository nodeRepository;
	private final InstanceRepository instanceRepository;
	private final EventService eventService;
	private final Clock clock;
	private final String downloadPrefix;

	public NodeUpdateService(AppSettingRepository settings, NodeRepository nodeRepository,
			InstanceRepository instanceRepository, EventService eventService, Clock clock,
			@Value("${app.release.download-prefix:https://github.com/CAPS-DGU/gpu-server-management/releases/download/}") String downloadPrefix) {
		this.settings = settings;
		this.nodeRepository = nodeRepository;
		this.instanceRepository = instanceRepository;
		this.eventService = eventService;
		this.clock = clock;
		this.downloadPrefix = downloadPrefix;
	}

	@Transactional(readOnly = true)
	public NodeUpdateSettings get() {
		Optional<AppSetting> version = settings.findById(APPROVED_VERSION);
		NodeUpdateSettings.ApprovedRelease approved = version
				.map(v -> new NodeUpdateSettings.ApprovedRelease(v.getValue(), text(APPROVED_URL), text(APPROVED_SHA256),
						v.getUpdatedAt()))
				.orElse(null);
		return new NodeUpdateSettings(intervalHours(), approved);
	}

	@Transactional
	public NodeUpdateSettings putInterval(Long adminId, int hours) {
		set(INTERVAL_HOURS, String.valueOf(hours), adminId);
		log.info("자동 업데이트 간격 변경 intervalHours={} adminId={}", hours, adminId);
		return get();
	}

	/** Runner 릴리스를 승인한다. 주소는 이 저장소 릴리스의 그 버전 아래여야 한다 */
	@Transactional
	public NodeUpdateSettings approve(Long adminId, ApproveReleaseRequest request) {
		if (!request.bundleUrl().startsWith(downloadPrefix + request.version() + "/")) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "설치 묶음의 주소가 이 릴리스의 것이 아닙니다.");
		}
		set(APPROVED_VERSION, request.version(), adminId);
		set(APPROVED_URL, request.bundleUrl(), adminId);
		set(APPROVED_SHA256, request.sha256(), adminId);
		eventService.recordRunnerReleaseApproved(request.version(), adminId);
		log.info("Runner 릴리스 승인 version={} adminId={}", request.version(), adminId);
		return get();
	}

	/** 승인을 거둔다. 장비는 지금 버전에 머문다 */
	@Transactional
	public NodeUpdateSettings revoke(Long adminId) {
		for (String key : new String[] { APPROVED_VERSION, APPROVED_URL, APPROVED_SHA256 }) {
			settings.findById(key).ifPresent(settings::delete);
		}
		log.info("Runner 릴리스 승인 취소 adminId={}", adminId);
		return get();
	}

	/** 동기화 응답에 담는 업데이트 계획 */
	@Transactional(readOnly = true)
	public SyncResponse.UpdatePlan plan(Node node) {
		return new SyncResponse.UpdatePlan(intervalHours(), text(APPROVED_VERSION), text(APPROVED_URL),
				text(APPROVED_SHA256), node.getLastUpdateAt());
	}

	/**
	 * Runner의 보고를 처리한다. 시작 요청은 장비 행을 잠근 채 활성 인스턴스가 없을 때만 허락한다.
	 * 배치 보고도 같은 행을 잠그므로, 허락한 뒤에는 그 장비에 인스턴스가 놓이지 않는다.
	 */
	@Transactional
	public NodeUpdateReply report(Long runnerNodeId, Long nodeId, NodeUpdateReport report) {
		if (!nodeId.equals(runnerNodeId)) {
			throw new ApiException(ErrorCode.NOT_FOUND, "장비를 찾을 수 없습니다.");
		}
		Node node = nodeRepository.findWithLockById(nodeId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "장비를 찾을 수 없습니다."));
		Instant now = clock.instant();
		node.recordRunnerVersion(report.runnerVersion());
		switch (report.phase()) {
			case REQUEST -> {
				if (node.isUpdating()) {
					return new NodeUpdateReply(true);
				}
				// 점검에 실패한 장비는 관리자가 해제하기 전에는 다시 업데이트하지 않는다
				if (node.isUpdateBlocked()) {
					return new NodeUpdateReply(false);
				}
				if (!instanceRepository.findActiveOnNode(nodeId).isEmpty()) {
					return new NodeUpdateReply(false);
				}
				node.beginUpdate(now);
				eventService.recordNodeUpdateStarted(node);
			}
			case FINISHED -> {
				node.finishUpdate(now, report.message());
				eventService.recordNodeUpdated(node);
			}
			case FAILED -> {
				node.failUpdate(report.message());
				eventService.recordNodeUpdateFailed(node);
			}
			case ABORTED -> {
				// 아무것도 바뀌지 않았으므로 막지 않는다. 사유는 이벤트에 남기고, 마지막 업데이트 시각은 그대로 둔다
				node.failUpdate(report.message());
				eventService.recordNodeUpdateFailed(node);
				node.abortUpdate();
			}
		}
		log.info("자동 업데이트 보고 nodeId={} phase={} runnerVersion={}", nodeId, report.phase(), report.runnerVersion());
		return new NodeUpdateReply(true);
	}

	private int intervalHours() {
		return settings.findById(INTERVAL_HOURS).map(s -> {
			try {
				return Integer.parseInt(s.getValue().strip());
			} catch (NumberFormatException e) {
				return DEFAULT_INTERVAL_HOURS;
			}
		}).orElse(DEFAULT_INTERVAL_HOURS);
	}

	private String text(String key) {
		return settings.findById(key).map(AppSetting::getValue).orElse(null);
	}

	private void set(String key, String value, Long adminId) {
		settings.findById(key).ifPresentOrElse(s -> s.change(value, adminId, clock.instant()),
				() -> settings.save(AppSetting.of(key, value, adminId, clock.instant())));
	}
}
