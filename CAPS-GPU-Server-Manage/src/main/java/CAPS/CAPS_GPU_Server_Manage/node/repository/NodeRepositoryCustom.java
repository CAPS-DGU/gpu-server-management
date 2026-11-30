package CAPS.CAPS_GPU_Server_Manage.node.repository;

import java.util.List;
import java.util.Map;

import CAPS.CAPS_GPU_Server_Manage.node.domain.Node;

/**
 * QueryDSL로 작성하는 장비 쿼리.
 * 다른 도메인의 테이블은 원래 그 도메인의 Service를 거쳐 사용하지만, 읽기 전용 집계는 예외로 Repository에서 직접 조회한다.
 * 여기서는 장비별 활성 인스턴스 수를 구하려고 instance 도메인의 테이블을 조회한다.
 */
public interface NodeRepositoryCustom {

	/** 모든 장비를 소유 연구실과 함께 조회한다. */
	List<Node> findAllWithLab();

	/** 장비 id별 활성 인스턴스 수(카드에 배치된 것만 센다). 활성 인스턴스가 없는 장비는 결과에 포함되지 않는다. */
	Map<Long, Long> countActiveInstancesByNode();
}
