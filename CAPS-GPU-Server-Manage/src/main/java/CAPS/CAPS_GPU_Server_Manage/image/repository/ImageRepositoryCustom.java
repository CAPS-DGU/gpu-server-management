package CAPS.CAPS_GPU_Server_Manage.image.repository;

import java.util.List;
import java.util.Map;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;

/** QueryDSL로 쓰는 이미지 쿼리 */
public interface ImageRepositoryCustom {

	/** 기본 이미지가 먼저, 그다음 이름순. enabledOnly가 true면 켜진 이미지만 읽는다. */
	List<Image> findAllInListOrder(boolean enabledOnly);

	/** 지금의 기본 이미지를 내리고 내린 행 수를 돌려준다. 새 기본 이미지를 올리기 바로 전에 부른다. */
	long clearDefault();

	/** 이미지 id마다 그 이미지로 떠 있는 활성 인스턴스 수. 활성 인스턴스가 없는 이미지는 들어 있지 않다. */
	Map<Long, Long> countActiveInstancesByImage();

	/**
	 * 이미지 표를 잠근다. 트랜잭션이 끝날 때까지 이미지를 추가하거나 고치는 다른 요청은 여기서 기다린다.
	 * 조회와, 이미지를 참조하는 행을 넣는 일(인스턴스 생성)은 막지 않는다.
	 */
	void lockForChange();
}
