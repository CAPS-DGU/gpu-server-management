package CAPS.CAPS_GPU_Server_Manage.global.response;

import java.util.List;

import org.springframework.data.domain.Page;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = """
		페이지 단위로 조회하는 목록의 응답. `page`(0부터 시작)와 `size`는 실제로 적용한 값이다.""")
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

	public static <T> PageResponse<T> from(Page<T> page) {
		return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(),
				page.getTotalPages());
	}
}
