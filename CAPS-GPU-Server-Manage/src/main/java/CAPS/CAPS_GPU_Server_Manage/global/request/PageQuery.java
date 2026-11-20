package CAPS.CAPS_GPU_Server_Manage.global.request;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/**
 * 페이지가 있는 목록의 page·size 쿼리(API 명세서 1.3). page는 0부터, size는 기본 20, 최대 100이다.
 * 범위를 벗어난 값은 오류로 답하지 않고 가까운 값으로 맞춘다. 실제로 쓴 값은 응답의 page·size에 나간다.
 */
public final class PageQuery {

	/** 컨트롤러의 @RequestParam 기본값으로 쓴다 */
	public static final String DEFAULT_PAGE = "0";
	public static final String DEFAULT_SIZE = "20";

	private static final int MAX_SIZE = 100;

	private PageQuery() {
	}

	public static Pageable of(int page, int size) {
		return PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_SIZE));
	}
}
