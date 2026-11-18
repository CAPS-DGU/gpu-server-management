package CAPS.CAPS_GPU_Server_Manage.global.response;

import java.util.List;

import org.springframework.data.domain.Page;

/** 페이지가 있는 목록의 응답 모양(API 명세서 1.3) */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

	public static <T> PageResponse<T> from(Page<T> page) {
		return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(),
				page.getTotalPages());
	}
}
