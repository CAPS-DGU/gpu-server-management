package CAPS.CAPS_GPU_Server_Manage.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import jakarta.servlet.http.Cookie;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/** 리프레시 토큰 재사용 허용 시간을 켠 서버: 방금 바꾼 토큰을 한 번 더 받고, 두 번째나 시간이 지난 뒤에는 받지 않는다 */
@TestPropertySource(properties = "app.auth.refresh-reuse-window=3s")
class RefreshReuseWindowIntegrationTest extends IntegrationTestSupport {

	@Test
	@DisplayName("응답을 잃어 옛 토큰을 다시 보내도 한 번은 로그인이 이어지고, 두 번째는 거절한다")
	void reuseOnce() throws Exception {
		insertUser("rrwuser", "RESEARCHER", "ACTIVE", false);
		Cookie first = login("rrwuser", PASSWORD).getResponse().getCookie("refresh_token");
		Cookie second = mockMvc.perform(post("/api/v1/auth/refresh").cookie(first)).andExpect(status().isOk())
				.andReturn().getResponse().getCookie("refresh_token");
		// 두 번째 토큰이 담긴 응답을 잃었다고 하고 첫 토큰을 다시 보낸다
		Cookie third = mockMvc.perform(post("/api/v1/auth/refresh").cookie(first)).andExpect(status().isOk())
				.andExpect(jsonPath("$.accessToken").isNotEmpty())
				.andReturn().getResponse().getCookie("refresh_token");
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(first)).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));
		// 새로 받은 토큰들은 그대로 쓸 수 있다
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(third)).andExpect(status().isOk());
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(second)).andExpect(status().isOk());
		// 시간이 지나면 바꾼 토큰은 받지 않는다
		Cookie fresh = login("rrwuser", PASSWORD).getResponse().getCookie("refresh_token");
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(fresh)).andExpect(status().isOk());
		Thread.sleep(3500);
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(fresh)).andExpect(status().isUnauthorized());
	}
}
