package CAPS.CAPS_GPU_Server_Manage.node.dto;

import CAPS.CAPS_GPU_Server_Manage.node.domain.GpuModel;

/** 다른 응답 안에 들어가는 그래픽카드 모델의 짧은 표현 */
public record GpuModelRef(Long id, String name) {

	public static GpuModelRef from(GpuModel model) {
		return new GpuModelRef(model.getId(), model.getName());
	}
}
