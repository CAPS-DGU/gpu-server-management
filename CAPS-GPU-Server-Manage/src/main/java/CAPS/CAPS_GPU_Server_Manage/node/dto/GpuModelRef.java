package CAPS.CAPS_GPU_Server_Manage.node.dto;

import CAPS.CAPS_GPU_Server_Manage.node.domain.GpuModel;

/** 다른 응답에 포함되는 그래픽카드 모델 요약 정보 */
public record GpuModelRef(Long id, String name) {

	public static GpuModelRef from(GpuModel model) {
		return new GpuModelRef(model.getId(), model.getName());
	}
}
