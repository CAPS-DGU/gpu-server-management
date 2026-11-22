package CAPS.CAPS_GPU_Server_Manage.global.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.querydsl.jpa.impl.JPAQueryFactory;

import jakarta.persistence.EntityManager;

/** QueryDSL 설정. 직접 작성하는 쿼리는 각 도메인의 XxxRepositoryImpl에서 이 팩토리로 만든다. */
@Configuration
public class QuerydslConfig {

	@Bean
	JPAQueryFactory jpaQueryFactory(EntityManager entityManager) {
		return new JPAQueryFactory(entityManager);
	}
}
