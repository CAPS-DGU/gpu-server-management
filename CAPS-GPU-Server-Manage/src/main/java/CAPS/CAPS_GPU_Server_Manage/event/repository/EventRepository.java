package CAPS.CAPS_GPU_Server_Manage.event.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import CAPS.CAPS_GPU_Server_Manage.event.domain.Event;

/** 저장은 Spring Data가, 조건이 붙는 조회는 EventRepositoryCustom이 담당한다. */
public interface EventRepository extends JpaRepository<Event, Long>, EventRepositoryCustom {

	/** 계정이 대상이거나 그 계정의 인스턴스에 관한 이벤트를 모두 지운다. 계정을 삭제할 때만 쓴다 */
	@Modifying(flushAutomatically = true)
	@Query("delete from Event e where e.user.id = :userId or e.instance.id in (select i.id from Instance i where i.user.id = :userId)")
	int deleteByUserOrItsInstances(@Param("userId") Long userId);
}
