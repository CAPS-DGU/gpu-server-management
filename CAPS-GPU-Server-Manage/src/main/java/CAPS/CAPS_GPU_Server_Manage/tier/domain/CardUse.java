package CAPS.CAPS_GPU_Server_Manage.tier.domain;

import java.util.List;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceStatus;
import CAPS.CAPS_GPU_Server_Manage.node.domain.Gpu;
import CAPS.CAPS_GPU_Server_Manage.node.domain.NodeStatus;

/**
 * 카드 한 장과 그 카드를 쓰고 있는 활성 인스턴스. 배치 판정, 생성 화면의 선택지 상태, 관리자 화면의 카드 그림이 모두 이 값을 쓴다. 저장하지 않는다.
 * 카드를 나눠 쓰는 인스턴스는 메모리 제한값 + 여유분만큼, 카드를 통째로 쓰는 인스턴스는 풀 전체를 차지한다.
 * accepting은 새 인스턴스를 받을 수 있는 카드인지다: 장비가 운영 중이고 온라인이며 동시 인스턴스 상한에 닿지 않았고,
 * 카드가 쓸 수 있는 상태이고, 카드 모델이 제공 중인 티어에 들어 있어야 한다.
 */
public record CardUse(Gpu gpu, boolean nodeOnline, boolean nodeFull, List<Occupant> occupants) {

	/** 카드를 쓰고 있는 활성 인스턴스 하나. whole이면 카드 전체를 차지한다 */
	public record Occupant(Long instanceId, String name, String sshUsername, InstanceStatus status, Long userId,
			String studentNo, String userName, Long tierId, String tierName, TierColor color, boolean whole,
			int cardCount, int vramLimitMib, Integer computeLimitPct) {
	}

	public GpuGrade grade() {
		return gpu.getModel().getGrade();
	}

	public int poolMib() {
		return gpu.getPoolMib();
	}

	/** 인스턴스 하나가 이 카드에서 차지하는 양 */
	public int debitOf(Occupant occupant) {
		return occupant.whole() ? poolMib() : occupant.vramLimitMib() + gpu.getModel().getMarginMib();
	}

	public long usedMib() {
		return Math.min(occupants.stream().mapToLong(this::debitOf).sum(), poolMib());
	}

	public long freeMib() {
		return Math.max(poolMib() - occupants.stream().mapToLong(this::debitOf).sum(), 0);
	}

	public boolean empty() {
		return occupants.isEmpty();
	}

	/** 카드에 적힌 메모리(GB) */
	public int nominalGib() {
		return gpu.getModel().nominalGib();
	}

	/** 운영 중인 장비의 카드이고 티어가 있는지(지금 자리가 없어도 이 카드에 둘 수 있는 선택지가 있다) */
	public boolean inService() {
		return gpu.getNode().getStatus() == NodeStatus.ACTIVE && grade() != null && grade().isOffered();
	}

	public boolean accepting() {
		return inService() && nodeOnline && !nodeFull && gpu.isAvailable() && !gpu.getNode().isUpdateBlocked();
	}

	/**
	 * 장비가 잠시 인스턴스를 받지 않는 상태인지: 업데이트 중이거나 업데이트 점검에 실패했거나, 점검 모드이거나, 보고가 끊겼다.
	 * 자리가 차서 받지 못하는 것(FULL)과 구분해 사용자에게 '서버 점검 중'으로 알린다.
	 */
	public boolean away() {
		NodeStatus status = gpu.getNode().getStatus();
		return status == NodeStatus.DRAINING || (status == NodeStatus.ACTIVE && (!nodeOnline || gpu.getNode().isUpdateBlocked()));
	}

	/** 점검 모드인 장비의 카드이고, 운영 중이었다면 이 선택지를 둘 수 있는지 */
	public boolean couldHostAfterMaintenance(Tier option, Integer upperGib) {
		return gpu.getNode().getStatus() == NodeStatus.DRAINING && grade() != null && grade().isOffered()
				&& fits(option, upperGib);
	}

	/** 나눠 쓰는 선택지 하나가 이 카드에서 차지하는 양: 가용 크기 + 손실 + 여유분 */
	public int needMib(Tier option) {
		return SlotMath.needMib(option.getUsableMib(), gpu.getModel().getLossMib(), gpu.getModel().getMarginMib());
	}

	/**
	 * 통째로 쓰는 선택지의 범위에 드는 카드인지. 카드에 적힌 메모리가 선택지의 VRAM 이상이고, 같은 티어에서 바로 위 VRAM(upperGib) 미만이어야 한다.
	 * 예: Entry 12 GB(위 선택지 24 GB)는 RTX 3060 12GB에는 놓이고 RTX 3090 24GB에는 놓이지 않는다.
	 */
	public boolean inBand(Tier option, Integer upperGib) {
		int nominal = nominalGib();
		return option.getVramGib() != null && nominal >= option.getVramGib() && (upperGib == null || nominal < upperGib);
	}

	/** 언젠가는 이 선택지를 받을 수 있는 카드인지(지금 비어 있는지는 보지 않는다) */
	public boolean canEverHost(Tier option, Integer upperGib) {
		return inService() && fits(option, upperGib);
	}

	/** 장비의 상태와 관계없이, 이 카드가 이 선택지를 둘 수 있는 카드인지 */
	private boolean fits(Tier option, Integer upperGib) {
		if (!option.allowsGrade(grade())) {
			return false;
		}
		return option.isWhole() ? inBand(option, upperGib) : needMib(option) <= poolMib();
	}

	/** 지금 이 선택지를 받을 수 있는 수. 통째로 쓰는 선택지는 0 또는 1이다(여러 장은 호출하는 쪽에서 묶는다) */
	public int room(Tier option, Integer upperGib) {
		if (!accepting() || !option.allowsGrade(grade())) {
			return 0;
		}
		if (option.isWhole()) {
			return empty() && inBand(option, upperGib) ? 1 : 0;
		}
		boolean wholeTaken = occupants.stream().anyMatch(Occupant::whole);
		return wholeTaken ? 0 : (int) (freeMib() / Math.max(needMib(option), 1));
	}

	/** 이 카드에서 이 선택지를 쓰고 있는 인스턴스 수 */
	public int used(Long tierId) {
		return (int) occupants.stream().filter(occupant -> occupant.tierId().equals(tierId)).count();
	}
}
