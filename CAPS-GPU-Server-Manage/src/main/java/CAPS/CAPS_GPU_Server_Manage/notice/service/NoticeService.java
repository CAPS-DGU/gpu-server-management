package CAPS.CAPS_GPU_Server_Manage.notice.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import CAPS.CAPS_GPU_Server_Manage.node.repository.NodeRepository;
import CAPS.CAPS_GPU_Server_Manage.notice.domain.Notice;
import CAPS.CAPS_GPU_Server_Manage.notice.domain.NoticeKind;
import CAPS.CAPS_GPU_Server_Manage.notice.dto.NoticeRequest;
import CAPS.CAPS_GPU_Server_Manage.notice.dto.NoticeResponse;
import CAPS.CAPS_GPU_Server_Manage.notice.dto.ServiceStatus;
import CAPS.CAPS_GPU_Server_Manage.notice.repository.NoticeRepository;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;

/** 공지(장애, 점검, 안내)와 서비스 상태 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NoticeService {

	/** 인스턴스를 받는 서버. 등록 대기, 측정 중, 운영 전 서버는 사용자에게 아직 없는 서버다 */
	private static final Set<NodeStatus> OFFERING = Set.of(NodeStatus.ACTIVE, NodeStatus.DRAINING);

	private final NoticeRepository noticeRepository;
	private final NodeRepository nodeRepository;
	private final UserRepository userRepository;
	private final AppProperties properties;
	private final Clock clock;

	/** 로그인 없이 부르는 상태 응답은 잠깐 담아 둔다(요청이 몰려도 DB를 매번 부르지 않게). 0이면 담지 않는다 */
	@org.springframework.beans.factory.annotation.Value("${app.status.cache-seconds:15}")
	private long cacheSeconds;
	private volatile ServiceStatus cached;

	public ServiceStatus status() {
		Instant now = clock.instant();
		ServiceStatus last = cached;
		if (last != null && cacheSeconds > 0 && last.generatedAt().plusSeconds(cacheSeconds).isAfter(now)) {
			return last;
		}
		ServiceStatus fresh = computeStatus(now);
		cached = fresh;
		return fresh;
	}

	private ServiceStatus computeStatus(Instant now) {
		int offlineSeconds = properties.node().offlineSeconds();
		List<Node> nodes = nodeRepository.findAll().stream().filter(n -> OFFERING.contains(n.getStatus())).toList();
		int online = (int) nodes.stream().filter(n -> n.isOnline(now, offlineSeconds)).count();
		int maintenance = (int) nodes.stream().filter(n -> n.getStatus() == NodeStatus.DRAINING).count();
		Instant offlineSince = nodes.stream()
				.filter(n -> !n.isOnline(now, offlineSeconds))
				.map(Node::getLastHeartbeatAt)
				.filter(java.util.Objects::nonNull)
				.min(Comparator.naturalOrder())
				.orElse(null);
		return new ServiceStatus(now, new ServiceStatus.Servers(nodes.size(), online, maintenance, offlineSince), current(now));
	}

	/** 지금 사용자에게 보이는 공지. 진행 중인 장애, 점검, 안내, 해결된 장애 순 */
	public List<NoticeResponse> current(Instant now) {
		return noticeRepository
				.findCandidates(now, now.plus(Notice.MAINTENANCE_AHEAD), now.minus(Notice.RESOLVED_KEPT))
				.stream()
				.filter(n -> n.visibleAt(now))
				.sorted(Comparator.comparingInt((Notice n) -> order(n, now)).thenComparing(Notice::getStartsAt, Comparator.reverseOrder()))
				.map(n -> NoticeResponse.of(n, now, false))
				.toList();
	}

	public List<NoticeResponse> adminList() {
		Instant now = clock.instant();
		return noticeRepository.findTop100ByOrderByStartsAtDescIdDesc().stream().map(n -> NoticeResponse.of(n, now, true)).toList();
	}

	@Transactional
	public NoticeResponse create(Long adminId, NoticeRequest request) {
		cached = null;
		if (request.kind() == null) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "공지의 종류를 골라 주세요.");
		}
		Instant now = clock.instant();
		Instant startsAt = request.startsAt() == null ? now : request.startsAt();
		check(request.kind(), startsAt, request.endsAt());
		Notice n = Notice.create(request.kind(), request.title().strip(), blankToNull(request.body()), startsAt,
				request.endsAt(), userRepository.getReferenceById(adminId), now);
		n.changeEnglish(blankToNull(request.titleEn()), blankToNull(request.bodyEn()), now);
		return NoticeResponse.of(noticeRepository.save(n), now, true);
	}

	@Transactional
	public NoticeResponse update(Long noticeId, NoticeRequest request) {
		cached = null;
		Notice n = find(noticeId);
		Instant now = clock.instant();
		Instant startsAt = request.startsAt() == null ? n.getStartsAt() : request.startsAt();
		check(n.getKind(), startsAt, request.endsAt());
		n.update(request.title().strip(), blankToNull(request.body()), startsAt, request.endsAt(), now);
		n.changeEnglish(blankToNull(request.titleEn()), blankToNull(request.bodyEn()), now);
		return NoticeResponse.of(n, now, true);
	}

	/** 장애를 해결로 표시하거나 해결을 취소한다 */
	@Transactional
	public NoticeResponse resolve(Long noticeId, boolean resolved) {
		cached = null;
		Notice n = find(noticeId);
		if (n.getKind() != NoticeKind.INCIDENT) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "장애 공지만 해결로 표시할 수 있습니다. 점검과 안내는 끝 시각을 정하세요.");
		}
		Instant now = clock.instant();
		n.resolve(resolved, now);
		return NoticeResponse.of(n, now, true);
	}

	@Transactional
	public void delete(Long noticeId) {
		cached = null;
		noticeRepository.delete(find(noticeId));
	}

	private Notice find(Long id) {
		return noticeRepository.findById(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private static void check(NoticeKind kind, Instant startsAt, Instant endsAt) {
		if (kind == NoticeKind.MAINTENANCE && endsAt == null) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "점검은 끝 시각을 정해 주세요.");
		}
		if (endsAt != null && !endsAt.isAfter(startsAt)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "끝 시각은 시작 시각보다 뒤여야 합니다.");
		}
	}

	private static String blankToNull(String s) {
		return s == null || s.isBlank() ? null : s.strip();
	}

	private static int order(Notice n, Instant now) {
		return switch (n.stageAt(now)) {
			case ONGOING -> n.getKind() == NoticeKind.INCIDENT ? 0 : n.getKind() == NoticeKind.MAINTENANCE ? 1 : 3;
			case SCHEDULED -> 2;
			case RESOLVED -> 4;
		};
	}
}
