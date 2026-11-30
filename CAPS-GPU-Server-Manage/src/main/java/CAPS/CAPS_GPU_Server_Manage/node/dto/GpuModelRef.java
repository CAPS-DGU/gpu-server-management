package CAPS.CAPS_GPU_Server_Manage.node.dto;

import CAPS.CAPS_GPU_Server_Manage.node.domain.GpuModel;

/**
 * 다른 응답에 포함되는 그래픽카드 모델 요약 정보. vramMib는 카드 전체 메모리, lossMib와 marginMib는 자리 하나의 필요량에 더하는 손실과 여유분이다
 * (필요량 = 크기의 가용 메모리 + 손실 + 여유분). grade는 등급이며 정하지 않았으면 null이다.
 */
public record GpuModelRef(Long id, String name, int vramMib, int lossMib, int marginMib, GradeRef grade) {

	public record GradeRef(Long id, String name, int rank) {
	}

	public static GpuModelRef from(GpuModel model) {
		CAPS.CAPS_GPU_Server_Manage.tier.domain.GpuGrade g = model.getGrade();
		return new GpuModelRef(model.getId(), model.getName(), model.getVramMib(), model.getLossMib(), model.getMarginMib(),
				g == null ? null : new GradeRef(g.getId(), g.getName(), g.getRank()));
	}
}
