package CAPS.CAPS_GPU_Server_Manage.image.repository;

import java.util.List;
import java.util.Map;

import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;

/** QueryDSL로 작성하는 이미지 쿼리 */
public interface ImageRepositoryCustom {

	/** 기본 이미지가 먼저, 그다음 이름순. enabledOnly가 true면 활성화된 이미지만 조회한다. */
	List<Image> findAllInListOrder(boolean enabledOnly);

	/** 현재 기본 이미지의 지정을 해제하고 해제한 행 수를 반환한다. 새 기본 이미지를 지정하기 직전에 호출한다. */
	long clearDefault();

	/** 이미지 id별로 해당 이미지를 사용 중인 활성 인스턴스 수. 활성 인스턴스가 없는 이미지는 결과에 포함되지 않는다. */
	Map<Long, Long> countActiveInstancesByImage();

	/**
	 * 이미지 테이블을 잠근다. 트랜잭션이 끝날 때까지 이미지를 추가하거나 수정하는 다른 요청은 여기서 기다린다.
	 * 조회와, 이미지를 참조하는 행을 추가하는 작업(인스턴스 생성)은 차단하지 않는다.
	 */
	void lockForChange();
}
