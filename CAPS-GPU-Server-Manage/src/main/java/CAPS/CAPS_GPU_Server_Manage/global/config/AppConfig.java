package CAPS.CAPS_GPU_Server_Manage.global.config;

import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 설정값 바인딩과 주기 작업을 켜고, 시각을 읽는 시계를 둔다. */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(AppProperties.class)
public class AppConfig {

	/** 경과 시간으로 판정하는 처리(요청 무응답 처리 등)가 읽는 시계. 테스트에서는 다른 시계를 넣어 시간을 건너뛴다 */
	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}
}
