package CAPS.CAPS_GPU_Server_Manage.tier.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		선택지가 놓일 카드의 안내. `model`은 카드 모델 이름(예: NVIDIA GeForce RTX 3060), `cards`는 카드 수,
		`shared`는 카드를 다른 사람과 나눠 쓰는지다. 지금 자리가 있으면 놓일 카드, 없으면 이 선택지를 받는 가장 작은 카드다.""")
public record CardHint(String model, int cards, boolean shared) {
}
