package CAPS.CAPS_GPU_Server_Manage.runner.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.global.security.RunnerNode;
import CAPS.CAPS_GPU_Server_Manage.image.repository.ImageRepository;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.Instance;
import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.node.domain.GpuModel;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;
import CAPS.CAPS_GPU_Server_Manage.node.repository.NodeRepository;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.SyncGpu;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.SyncInstance;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.SyncNode;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.SyncResponse;
import CAPS.CAPS_GPU_Server_Manage.runner.dto.SyncSpec;
import CAPS.CAPS_GPU_Server_Manage.storage.service.HomeService;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.CardUse;
import CAPS.CAPS_GPU_Server_Manage.tier.domain.Tier;
import CAPS.CAPS_GPU_Server_Manage.tier.repository.TierRepository;
import CAPS.CAPS_GPU_Server_Manage.tier.service.PlacementService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.node.service.NodeUpdateService;
import lombok.RequiredArgsConstructor;

/**
 * Runner에 전달하는 기대 상태. 장비마다 도는 Runner가 2초마다 가져가 실제 상태와 비교한다.
 * 장비별 토큰으로 호출하므로 그 장비의 것만 돌려준다: 장비와 카드, 그 장비에 배치된 활성 인스턴스, 그리고 장비가 운영 중이고 온라인이면
 * 아직 배치되지 않은 접수 상태 인스턴스 중 그 장비의 카드에 지금 놓을 수 있는 VRAM 선택지의 것(backend-integration.md 1번).
 * 카드마다 보내는 선택지별 자리(tiers)는 카드의 빈 메모리로 그때그때 구한 값이다(PlacementService): 사용 중인 수 + 지금 더 놓을 수 있는 수.
 * 배치 전 인스턴스는 여러 장비에 함께 보일 수 있고, 먼저 선점(PROVISIONING)한 장비가 가져간다.
 * 쿼리 수가 장비나 인스턴스 수에 따라 늘지 않게 한다.
 */
@Service
@RequiredArgsConstructor
public class RunnerSyncService {

	private final NodeRepository nodeRepository;
	private final PlacementService placementService;
	private final TierRepository tierRepository;
	private final InstanceRepository instanceRepository;
	private final CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceSettingService instanceSettingService;
	private final NodeUpdateService nodeUpdateService;
	private final ImageRepository imageRepository;
	private final HomeService homeService;
	private final AppProperties properties;
	private final Clock clock;

	@Transactional(readOnly = true)
	public SyncResponse sync(RunnerNode runner) {
		Instant now = clock.instant();
		// 필터가 토큰으로 장비를 찾은 뒤 그사이 장비가 삭제됐으면 토큰도 함께 없어진 것이다
		Node node = nodeRepository.findById(runner.nodeId()).orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID));
		List<CardUse> cards = placementService.cards(node.getId()).stream()
				.sorted(Comparator.comparingInt(card -> card.gpu().getDeviceIndex()))
				.toList();
		List<Tier> options = tierRepository.findAllOptions().stream().filter(Tier::isEnabled).toList();
		Map<Long, Integer> bands = PlacementService.upperBands(options);

		List<SyncGpu> syncGpus = cards.stream()
				.map(card -> new SyncGpu(card.gpu().getDeviceIndex(), card.gpu().getUuid(),
						options.stream()
								.filter(option -> option.allowsGrade(card.grade()))
								.map(option -> {
									int used = card.used(option.getId());
									return new SyncGpu.TierSlots(option.getId(), used + card.room(option, bands.get(option.getId())),
											used);
								})
								.toList(),
						card.gpu().getUnavailableReason()))
				.toList();
		SyncNode syncNode = new SyncNode(node.getId(), node.getName(), node.getHost(), node.getStatus(),
				node.getLab() == null ? null : node.getLab().getId(), node.getMaxInstances(), syncGpus);

		// 배치 전 인스턴스는 운영 중이고 온라인인 장비에만, 이 장비에 지금 놓을 수 있는 선택지의 것만 보낸다
		boolean accepting = node.getStatus() == NodeStatus.ACTIVE && !node.isUpdateBlocked()
				&& node.isOnline(now, properties.node().offlineSeconds());
		Set<Long> tierIds = !accepting ? Set.of()
				: options.stream()
						.filter(option -> PlacementService.best(option, bands.get(option.getId()), cards).isPresent())
						.map(Tier::getId)
						.collect(Collectors.toSet());
		List<Instance> instances = instanceRepository.findForRunner(node.getId(), tierIds);
		// 사용 기간이 남은 키 중에서, 인스턴스 설정에서 키를 골랐으면 그 키만
		Map<Long, List<String>> keys = instanceSettingService.publicKeysOf(instances);
		// 여러 카드를 쓰는 인스턴스의 카드(첫 카드가 먼저)
		Map<Long, List<Gpu>> placedCards = new LinkedHashMap<>();
		for (CardUse card : cards) {
			for (CardUse.Occupant occupant : card.occupants()) {
				placedCards.computeIfAbsent(occupant.instanceId(), id -> new java.util.ArrayList<>()).add(card.gpu());
			}
		}

		// SSH 게이트웨이가 인스턴스에 접속할 때 쓰는 키를 사용자의 키와 함께 허용한다(사용자는 게이트웨이에서 자기 키로 확인받는다)
		String gatewayKey = properties.access().gatewayPublicKey();
		List<SyncInstance> syncInstances = instances.stream()
				.map(instance -> toSync(instance, placedCards.getOrDefault(instance.getId(), List.of()),
						properties.notebook().enabled(),
						withGatewayKey(keys.getOrDefault(instance.getId(), List.of()), gatewayKey),
						instanceSettingService.envOf(instance.getSshUsername())))
				.toList();

		List<SyncResponse.GpuModelConstants> models = cards.stream()
				.map(card -> card.gpu().getModel())
				.collect(Collectors.toMap(GpuModel::getName, model -> model, (a, b) -> a, LinkedHashMap::new))
				.values().stream()
				.map(model -> new SyncResponse.GpuModelConstants(model.getName(), model.getLossMib(), model.getMarginMib()))
				.toList();
		List<SyncResponse.ImageRef> images = imageRepository.findAllInListOrder(true).stream()
				.map(image -> new SyncResponse.ImageRef(image.getId(), image.getReference()))
				.toList();
		return new SyncResponse(now, List.of(syncNode), syncInstances, properties.tier().smallerToleranceMib(), models,
				images, homeService.namesToDelete(), nodeUpdateService.plan(node));
	}

	private static List<String> withGatewayKey(List<String> userKeys, String gatewayKey) {
		if (gatewayKey == null) {
			return userKeys;
		}
		List<String> all = new java.util.ArrayList<>(userKeys);
		all.add(gatewayKey);
		return all;
	}

	/** 컨테이너에 넣을 환경 변수: 사용자가 인스턴스 설정에 정한 것에 플랫폼이 정하는 것을 더한다(같은 이름이면 플랫폼 쪽) */
	private static Map<String, String> envOf(Instance instance, Map<String, String> userEnv) {
		if (instance.getJupyterToken() == null) {
			return userEnv;
		}
		Map<String, String> env = new LinkedHashMap<>(userEnv);
		env.put("JUPYTER_TOKEN", instance.getJupyterToken());
		return env;
	}

	private static SyncInstance toSync(Instance instance, List<Gpu> placedCards, boolean notebookEnabled,
			List<String> sshPublicKeys, Map<String, String> userEnv) {
		User user = instance.getUser();
		Gpu gpu = instance.getGpu();
		// 첫 카드(instance.gpu)를 앞에 두고, 나머지는 카드 번호순
		List<Gpu> all = gpu == null ? List.of()
				: java.util.stream.Stream.concat(java.util.stream.Stream.of(gpu),
						placedCards.stream().filter(card -> !card.getId().equals(gpu.getId()))
								.sorted(Comparator.comparingInt(Gpu::getDeviceIndex)))
						.toList();
		SyncInstance.Placement placement = gpu == null ? null
				: new SyncInstance.Placement(gpu.getNode().getId(), gpu.getDeviceIndex(), gpu.getUuid(),
						all.size() > 1 ? all.stream().map(Gpu::getDeviceIndex).toList() : null,
						all.size() > 1 ? all.stream().map(Gpu::getUuid).toList() : null);
		SyncSpec spec = new SyncSpec(instance.getSshUsername(),
				new SyncSpec.SpecUser(user.getId(), user.getStudentNo(), user.getLab() == null ? null : user.getLab().getId(),
						instance.uid()),
				instance.getImageReference(), instance.getImage().calibrationReference(), instance.getTier().getId(),
				instance.getUsableMib(),
				instance.getTier().isWhole(), instance.getTier().isWhole() ? instance.getTier().getCardCount() : 1,
				instance.getVramLimitMib(), instance.getComputeLimitPct(), instance.getDiskQuotaGb(),
				envOf(instance, userEnv),
				new SyncSpec.Home(instance.getSshUsername(), instance.getDiskQuotaGb(), instance.isSystemReset()),
				notebookEnabled && instance.isJupyterEnabled() && instance.getJupyterToken() != null
						? new SyncSpec.Notebook(AppProperties.Notebook.basePath(instance.getId())) : null);
		boolean stopping = instance.getStatus() == InstanceStatus.STOPPING;
		return new SyncInstance(instance.getId(), instance.getStatus(), RunnerReportService.desiredOf(instance.getStatus()),
				instance.getCreatedAt(), placement, instance.getTunnelPort(), instance.getNotebookTunnelPort(), spec,
				new SyncInstance.Tools(instance.isJupyterEnabled(), instance.isTensorboardEnabled()), sshPublicKeys,
				stopping ? instance.getEndReason() : null);
	}
}
