package CAPS.CAPS_GPU_Server_Manage.global.config;

import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 설정값 바인딩과 스케줄 작업을 활성화하고, 현재 시각을 제공하는 Clock을 등록한다. */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(AppProperties.class)
public class AppConfig {

	/** 경과 시간으로 판정하는 로직(요청 무응답 처리 등)이 사용하는 Clock. 테스트에서는 다른 Clock을 넣어 시간을 건너뛴다 */
	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}
}
