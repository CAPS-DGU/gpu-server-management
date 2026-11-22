package CAPS.CAPS_GPU_Server_Manage.event.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.event.domain.Event;

/** 저장은 Spring Data가, 조건이 붙는 조회는 EventRepositoryCustom이 담당한다. */
public interface EventRepository extends JpaRepository<Event, Long>, EventRepositoryCustom {
}
