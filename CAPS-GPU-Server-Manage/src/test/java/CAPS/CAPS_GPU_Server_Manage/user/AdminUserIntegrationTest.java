package CAPS.CAPS_GPU_Server_Manage.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import CAPS.CAPS_GPU_Server_Manage.user.domain.PasswordPolicy;
import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.storage.service.HomeService;
import CAPS.CAPS_GPU_Server_Manage.user.domain.User;
import CAPS.CAPS_GPU_Server_Manage.user.repository.UserRepository;
import jakarta.servlet.http.Cookie;

/** 관리자의 사용자 관리(목록, 수정, 가입 신청 거절, 삭제, 비밀번호 초기화)를 실제 PostgreSQL에서 확인한다. */
class AdminUserIntegrationTest extends IntegrationTestSupport {

	private static final String USERS = "/api/v1/admin/users";
	private static final String ME = "/api/v1/users/me";
	private static final String REFRESH_COOKIE = "refresh_token";

	@Autowired
	private HomeService homeService;

	@Autowired
	UserRepository userRepository;

	@Autowired
	TransactionTemplate transactionTemplate;

	@Test
	@DisplayName("목록은 승인 대기가 맨 위, 그다음 최근 가입순이고 검색어, 역할, 연구실, 상태로 필터링한다")
	void listPendingFirstAndFilters() throws Exception {
		insertUser("listadmin", "ADMIN", "ACTIVE", false);
		insertUser("listuser0", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("listadmin", PASSWORD));
		int labId = insertLab("목록 연구실");
		// 이름에 같은 표식을 넣어, 다른 테스트가 만든 계정과 섞이지 않게 검색어로 구분한다
		int oldActive = insertListed("list0001", "목록표식 오래된", "STUDENT", "ACTIVE", null, "2026-11-01T00:00:00Z");
		int newActive = insertListed("list0002", "목록표식 최근", "RESEARCHER", "ACTIVE", labId, "2026-11-10T00:00:00Z");
		int oldPending = insertListed("list0003", "목록표식 대기 먼저", "STUDENT", "PENDING", null, "2026-11-02T00:00:00Z");
		int newPending = insertListed("list0004", "목록표식 대기 나중", "STUDENT", "PENDING", null, "2026-11-05T00:00:00Z");
		int disabled = insertListed("list0005", "목록표식 꺼짐", "STUDENT", "DISABLED", labId, "2026-11-12T00:00:00Z");

		list(admin, "q", "목록표식")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[*].id").value(contains(newPending, oldPending, disabled, newActive, oldActive)))
				.andExpect(jsonPath("$.totalElements").value(5))
				.andExpect(jsonPath("$.page").value(0))
				.andExpect(jsonPath("$.size").value(20))
				.andExpect(jsonPath("$.content[3].studentNo").value("list0002"))
				.andExpect(jsonPath("$.content[3].role").value("RESEARCHER"))
				.andExpect(jsonPath("$.content[3].lab.name").value("목록 연구실"))
				.andExpect(jsonPath("$.content[3].activeInstances").value(0))
				.andExpect(jsonPath("$.content[3].createdAt").value("2026-11-10T00:00:00Z"))
				.andExpect(jsonPath("$.content[0].lab").value(nullValue()));

		// 검색어는 학번에서도 찾고, 대소문자를 구분하지 않으며, %와 _는 문자 그대로 검색한다
		list(admin, "q", "LIST0002").andExpect(jsonPath("$.content[*].id").value(contains(newActive)));
		list(admin, "q", "목록표식%").andExpect(jsonPath("$.totalElements").value(0));
		list(admin, "q", "목록표식_").andExpect(jsonPath("$.totalElements").value(0));

		list(admin, "q", "목록표식", "role", "RESEARCHER").andExpect(jsonPath("$.content[*].id").value(contains(newActive)));
		list(admin, "q", "목록표식", "labId", String.valueOf(labId))
				.andExpect(jsonPath("$.content[*].id").value(contains(disabled, newActive)));
		// 화면 위의 "승인 대기 N명"은 이렇게 센다
		list(admin, "q", "목록표식", "status", "PENDING", "size", "1")
				.andExpect(jsonPath("$.totalElements").value(2))
				.andExpect(jsonPath("$.content.length()").value(1))
				.andExpect(jsonPath("$.totalPages").value(2));
		list(admin, "q", "목록표식", "size", "2", "page", "1")
				.andExpect(jsonPath("$.content[*].id").value(contains(disabled, newActive)));
		// 범위를 벗어난 page, size는 가까운 값으로 보정한다
		list(admin, "q", "목록표식", "size", "1000", "page", "-1")
				.andExpect(jsonPath("$.size").value(100))
				.andExpect(jsonPath("$.page").value(0));

		list(admin, "role", "BOSS")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		// 널 문자가 포함된 검색어는 DB까지 가지 않는다
		list(admin, "q", "목록\u0000표식")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		list(accessToken(login("listuser0", PASSWORD)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
	}

	@Test
	@DisplayName("역할과 소속을 바꾸면 계정의 권한이 바로 달라지고, 비활성화하면 로그인과 재발급이 거절된다")
	void updateRoleLabAndStatus() throws Exception {
		insertUser("updadmin", "ADMIN", "ACTIVE", false);
		insertUser("upduser01", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("updadmin", PASSWORD));
		MvcResult userLogin = login("upduser01", PASSWORD);
		String user = accessToken(userLogin);
		Cookie userCookie = userLogin.getResponse().getCookie(REFRESH_COOKIE);
		int userId = userId("upduser01");
		int labId = insertLab("변경 연구실");

		update(admin, userId, Map.of("role", "RESEARCHER", "labId", labId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.role").value("RESEARCHER"))
				.andExpect(jsonPath("$.lab.name").value("변경 연구실"));
		mockMvc.perform(get(ME).header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(jsonPath("$.role").value("RESEARCHER"))
				.andExpect(jsonPath("$.lab.id").value(labId));

		// 관리자로 변경하면 이미 발급된 토큰으로도 관리자 API를 호출할 수 있고, 역할을 낮추면 다시 거절된다
		list(user).andExpect(status().isForbidden());
		update(admin, userId, Map.of("role", "ADMIN")).andExpect(status().isOk());
		list(user).andExpect(status().isOk());
		// 보내지 않은 소속은 그대로다
		update(admin, userId, Map.of("role", "STUDENT")).andExpect(jsonPath("$.lab.name").value("변경 연구실"));
		list(user).andExpect(status().isForbidden());

		// labId를 null로 보내면 소속이 해제되고, 이름은 앞뒤 공백을 제거하고 저장한다
		update(admin, userId, Collections.singletonMap("labId", null)).andExpect(jsonPath("$.lab").value(nullValue()));
		update(admin, userId, Map.of("name", "  새 이름  ")).andExpect(jsonPath("$.name").value("새 이름"));

		// 비활성화하면 로그인이 거절되고, 이미 발급된 액세스 토큰과 리프레시 토큰도 사용할 수 없다
		update(admin, userId, Map.of("status", "DISABLED")).andExpect(jsonPath("$.status").value("DISABLED"));
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "upduser01", "password", PASSWORD)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
		mockMvc.perform(get(ME).header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(userCookie)).andExpect(status().isUnauthorized());

		// 다시 활성화하면 로그인은 되지만, 끊긴 로그인이 복구되지는 않는다
		update(admin, userId, Map.of("status", "ACTIVE")).andExpect(jsonPath("$.status").value("ACTIVE"));
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(userCookie)).andExpect(status().isUnauthorized());
		login("upduser01", PASSWORD);
	}

	@Test
	@DisplayName("승인 대기 계정의 상태, 자기 계정의 역할과 상태는 바꿀 수 없고, 거절한 요청은 아무것도 바꾸지 않는다")
	void updateRejections() throws Exception {
		insertUser("rejadmin", "ADMIN", "ACTIVE", false);
		insertUser("rejpend01", "STUDENT", "PENDING", false);
		insertUser("rejuser01", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("rejadmin", PASSWORD));
		int adminId = userId("rejadmin");
		int pendingId = userId("rejpend01");
		int userId = userId("rejuser01");

		// 승인은 승인 API로만 한다
		update(admin, pendingId, Map.of("status", "ACTIVE"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		update(admin, userId, Map.of("status", "PENDING"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		assertThat(column("status", pendingId)).isEqualTo("PENDING");
		assertThat(column("status", userId)).isEqualTo("ACTIVE");

		// 자기 계정: 역할과 상태는 바꿀 수 없고, 현재 값 그대로 보내거나 이름만 수정하는 것은 허용한다
		update(admin, adminId, Map.of("role", "STUDENT"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		update(admin, adminId, Map.of("status", "DISABLED")).andExpect(status().isForbidden());
		update(admin, adminId, Map.of("role", "ADMIN", "status", "ACTIVE", "name", "관리자 본인"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("관리자 본인"));

		// 없는 연구실이면 함께 보낸 역할도 바뀌지 않는다
		update(admin, userId, Map.of("role", "RESEARCHER", "labId", 999999))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		assertThat(column("role", userId)).isEqualTo("STUDENT");
		update(admin, 999999, Map.of("role", "RESEARCHER")).andExpect(status().isNotFound());
		update(admin, userId, Map.of("role", "BOSS")).andExpect(status().isBadRequest());
		update(admin, userId, Map.of("name", " 　 "))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.fieldErrors[0].field").value("name"));
		update(admin, userId, Map.of("name", "가".repeat(51))).andExpect(status().isBadRequest());
	}

	@Test
	@DisplayName("가입 신청 거절과 계정 삭제: 키와 로그인이 함께 삭제되고 같은 학번으로 다시 신청할 수 있다. 기록이 있는 계정도 인스턴스가 끝난 뒤에는 기록, 홈과 함께 삭제된다")
	void deleteUsers() throws Exception {
		insertUser("deladmin", "ADMIN", "ACTIVE", false);
		insertUser("delpend01", "STUDENT", "PENDING", false);
		insertUser("deluser01", "STUDENT", "ACTIVE", false);
		insertUser("delcred01", "STUDENT", "ACTIVE", false);
		insertUser("delinst01", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("deladmin", PASSWORD));

		// 가입 신청 거절: 계정이 삭제되고 같은 학번으로 다시 신청할 수 있다
		int pendingId = userId("delpend01");
		remove(admin, pendingId).andExpect(status().isNoContent());
		remove(admin, pendingId)
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		mockMvc.perform(json(post("/api/v1/auth/signup"),
				Map.of("studentNo", "delpend01", "name", "다시 신청", "password", PASSWORD, "consent", true)))
				.andExpect(status().isCreated());

		// 로그인과 SSH 키가 있던 계정: 둘 다 함께 삭제되고, 이미 발급된 토큰은 사용할 수 없다
		int userId = userId("deluser01");
		MvcResult deletedLogin = login("deluser01", PASSWORD);
		String user = accessToken(deletedLogin);
		jdbcTemplate.update("INSERT INTO ssh_key (user_id, name, public_key, fingerprint) VALUES (?, '노트북', 'ssh-ed25519 AAAA', 'SHA256:x')",
				userId);
		remove(admin, userId).andExpect(status().isNoContent());
		assertThat(count("ssh_key", userId)).isZero();
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(deletedLogin.getResponse().getCookie(REFRESH_COOKIE)))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get(ME).header(HttpHeaders.AUTHORIZATION, bearer(user)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("TOKEN_INVALID"));

		// 크레딧 내역, 인스턴스 기록, 알림, 홈이 있는 계정: 실행 중인 인스턴스가 있는 동안에는 삭제를 거절한다
		int ownerId = userId("delinst01");
		jdbcTemplate.update("UPDATE users SET credit_balance = 10 WHERE id = ?", ownerId);
		jdbcTemplate.update("INSERT INTO credit_transaction (user_id, type, amount, balance_after, created_by) VALUES (?, 'GRANT', 10, 10, ?)",
				ownerId, userId("deladmin"));
		int tierId = jdbcTemplate.queryForObject(
				"INSERT INTO tier (name, usable_mib, disk_quota_gb) VALUES ('삭제확인', 1024, 10) RETURNING id", Integer.class);
		int imageId = jdbcTemplate.queryForObject(
				"INSERT INTO image (name, kind, reference) VALUES ('삭제확인', 'RUNTIME', 'example/image:1') RETURNING id", Integer.class);
		int instanceId = jdbcTemplate.queryForObject("INSERT INTO instance (user_id, tier_id, image_id, ssh_username, status, usable_mib, "
				+ "credit_per_hour, disk_quota_gb, image_reference) VALUES (?, ?, ?, 'delinst01-a', 'RUNNING', 1024, 0, 10, 'example/image:1') "
				+ "RETURNING id", Integer.class, ownerId, tierId, imageId);
		jdbcTemplate.update("INSERT INTO credit_transaction (user_id, type, amount, balance_after, instance_id) VALUES (?, 'USAGE', 0, 10, ?)",
				ownerId, instanceId);
		jdbcTemplate.update("INSERT INTO event (type, severity, instance_id, user_id, message) VALUES ('INSTANCE_TERMINATED', 'WARNING', ?, ?, '확인')",
				instanceId, ownerId);
		jdbcTemplate.update("INSERT INTO home_volume (ssh_username, user_id, size_gb) VALUES ('delinst01-a', ?, 10), ('delinst01-old', ?, 10)",
				ownerId, ownerId);
		jdbcTemplate.update("UPDATE home_volume SET deleted_at = now() WHERE ssh_username = 'delinst01-old'");
		// 이 계정이 다른 사람에게 준 크레딧은 받은 사람의 내역에 남는다
		int otherId = userId("delcred01");
		jdbcTemplate.update("INSERT INTO credit_transaction (user_id, type, amount, balance_after, created_by) VALUES (?, 'GRANT', 5, 5, ?)",
				otherId, ownerId);
		remove(admin, ownerId)
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("USER_IN_USE"));
		assertThat(column("status", ownerId)).isEqualTo("ACTIVE");
		assertThat(count("credit_transaction", ownerId)).isEqualTo(2);

		// 인스턴스가 끝난 뒤에는 삭제된다: 인스턴스 기록, 크레딧 내역, 알림이 함께 지워지고 홈은 소유자 없이 삭제가 요청된다
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE id = ?", instanceId);
		remove(admin, ownerId).andExpect(status().isNoContent());
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM users WHERE id = ?", Integer.class, ownerId)).isZero();
		assertThat(count("instance", ownerId) + count("credit_transaction", ownerId) + count("event", ownerId)).isZero();
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM event WHERE instance_id = ?", Integer.class, instanceId)).isZero();
		assertThat(jdbcTemplate.queryForMap("SELECT user_id, delete_requested_at IS NOT NULL AS requested, deleted_at FROM home_volume "
				+ "WHERE ssh_username = 'delinst01-a'"))
				.containsEntry("user_id", null).containsEntry("requested", true).containsEntry("deleted_at", null);
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM home_volume WHERE ssh_username = 'delinst01-old'", Integer.class)).isZero();
		assertThat(jdbcTemplate.queryForMap("SELECT amount::text AS amount, created_by FROM credit_transaction WHERE user_id = ?", otherId))
				.containsEntry("amount", "5.00").containsEntry("created_by", null);
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM event WHERE type = 'USER_DELETED' AND message = '계정 삭제: delinst01' "
				+ "AND payload ->> 'studentNo' = 'delinst01' AND payload ->> 'name' IS NOT NULL AND payload ->> 'adminName' IS NOT NULL",
				Integer.class)).isEqualTo(1);

		// 같은 학번으로 계정을 다시 만들어도, 이전 홈이 지워지기 전에는 같은 이름의 홈을 이어받지 못한다
		insertUser("delinst01", "STUDENT", "ACTIVE", false);
		User again = userRepository.findById((long) userId("delinst01")).orElseThrow();
		assertThatThrownBy(() -> homeService.prepareFor(again, "delinst01-a", 10))
				.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.HOME_BEING_DELETED));
		// Runner가 이미지를 지웠다고 알리면 행이 지워지고 그 이름을 다시 쓸 수 있다
		assertThat(homeService.namesToDelete()).contains("delinst01-a");
		homeService.markDeleted("delinst01-a");
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM home_volume WHERE ssh_username = 'delinst01-a'", Integer.class)).isZero();
		assertThatCode(() -> homeService.prepareFor(again, "delinst01-a", 10)).doesNotThrowAnyException();

		// 자기 계정은 삭제할 수 없다
		remove(admin, userId("deladmin"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
	}

	@Test
	@DisplayName("비밀번호를 초기화하면 임시 비밀번호로만 로그인되고, 바꾸기 전까지 다른 API를 사용할 수 없다")
	void resetPassword() throws Exception {
		insertUser("rstadmin", "ADMIN", "ACTIVE", false);
		insertUser("rstuser01", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("rstadmin", PASSWORD));
		int userId = userId("rstuser01");
		Cookie before = login("rstuser01", PASSWORD).getResponse().getCookie(REFRESH_COOKIE);

		MvcResult reset = mockMvc.perform(post(USERS + "/{id}/reset-password", userId).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isOk())
				.andReturn();
		String temporary = JsonPath.read(reset.getResponse().getContentAsString(), "$.temporaryPassword");
		assertThat(temporary).matches(PasswordPolicy.REGEX);

		// 이전 비밀번호와 이전 로그인은 더 이상 사용할 수 없다
		mockMvc.perform(json(post("/api/v1/auth/login"), Map.of("studentNo", "rstuser01", "password", PASSWORD)))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(post("/api/v1/auth/refresh").cookie(before)).andExpect(status().isUnauthorized());

		// 임시 비밀번호로 로그인하면 비밀번호부터 바꿔야 한다
		MvcResult login = login("rstuser01", temporary);
		String token = accessToken(login);
		assertThat((Boolean) JsonPath.read(login.getResponse().getContentAsString(), "$.user.mustChangePassword")).isTrue();
		mockMvc.perform(get(ME + "/ssh-keys").header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
		mockMvc.perform(json(patch(ME + "/password"), Map.of("currentPassword", temporary, "newPassword", "next-Pass5678"))
				.header(HttpHeaders.AUTHORIZATION, bearer(token)))
				.andExpect(status().isNoContent());
		mockMvc.perform(get(ME + "/ssh-keys").header(HttpHeaders.AUTHORIZATION, bearer(token))).andExpect(status().isOk());

		mockMvc.perform(post(USERS + "/999999/reset-password").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
				.andExpect(status().isNotFound());
	}

	@Test
	@DisplayName("두 관리자가 동시에 서로의 역할을 낮춰도 한쪽만 통과해 관리자가 남는다")
	void mutualDemotionKeepsAnAdmin() throws Exception {
		insertUser("mutadmin1", "ADMIN", "ACTIVE", false);
		insertUser("mutadmin2", "ADMIN", "ACTIVE", false);
		String first = accessToken(login("mutadmin1", PASSWORD));
		String second = accessToken(login("mutadmin2", PASSWORD));
		int firstId = userId("mutadmin1");
		int secondId = userId("mutadmin2");

		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			CountDownLatch start = new CountDownLatch(1);
			Future<Integer> firstDemotesSecond = pool.submit(() -> {
				start.await();
				return update(first, secondId, Map.of("role", "STUDENT")).andReturn().getResponse().getStatus();
			});
			Future<Integer> secondDemotesFirst = pool.submit(() -> {
				start.await();
				return update(second, firstId, Map.of("role", "STUDENT")).andReturn().getResponse().getStatus();
			});
			start.countDown();
			assertThat(List.of(firstDemotesSecond.get(), secondDemotesFirst.get())).containsExactlyInAnyOrder(200, 403);
		} finally {
			pool.shutdownNow();
		}
		Integer admins = jdbcTemplate.queryForObject(
				"SELECT count(*) FROM users WHERE id IN (?, ?) AND role = 'ADMIN'", Integer.class, firstId, secondId);
		assertThat(admins).isEqualTo(1);
	}

	@Test
	@DisplayName("로그인을 처리하는 사이에 관리자가 계정을 비활성화해도, 로그인 시각을 기록하면서 비활성화된 상태를 되돌리지 않는다")
	void loginInProgressDoesNotRevertDisable() throws Exception {
		insertUser("dynadmin", "ADMIN", "ACTIVE", false);
		insertUser("dynuser01", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("dynadmin", PASSWORD));
		int userId = userId("dynuser01");

		ExecutorService otherRequest = Executors.newSingleThreadExecutor();
		try {
			transactionTemplate.executeWithoutResult(tx -> {
				// 로그인 처리와 같은 순서다. 계정을 조회하고(이때는 ACTIVE), 조금 뒤에 로그인 시각을 기록한다
				User loaded = userRepository.findByStudentNo("dynuser01").orElseThrow();
				// 그사이 다른 요청에서 관리자가 계정을 비활성화한다
				assertThat(await(otherRequest.submit(
						() -> update(admin, userId, Map.of("status", "DISABLED")).andReturn().getResponse().getStatus())))
						.isEqualTo(200);
				loaded.recordLogin(Instant.now());
			});
		} finally {
			otherRequest.shutdownNow();
		}
		assertThat(column("last_login_at", userId)).isNotNull();
		assertThat(column("status", userId)).isEqualTo("DISABLED");
	}

	private ResultActions list(String token, String... params) throws Exception {
		var request = get(USERS).header(HttpHeaders.AUTHORIZATION, bearer(token));
		for (int i = 0; i < params.length; i += 2) {
			request.param(params[i], params[i + 1]);
		}
		return mockMvc.perform(request);
	}

	private ResultActions update(String token, int userId, Map<String, ?> body) throws Exception {
		return mockMvc.perform(json(patch(USERS + "/{id}", userId), body).header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private ResultActions remove(String token, int userId) throws Exception {
		return mockMvc.perform(delete(USERS + "/{id}", userId).header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	/** 가입 시각까지 지정해 로그인하지 않는 계정을 넣는다. */
	private int insertListed(String studentNo, String name, String role, String status, Integer labId, String createdAt) {
		return jdbcTemplate.queryForObject(
				"INSERT INTO users (student_no, password_hash, name, role, status, lab_id, created_at) "
						+ "VALUES (?, 'x', ?, ?, ?, ?, ?::timestamptz) RETURNING id",
				Integer.class, studentNo, name, role, status, labId, createdAt);
	}

	private int count(String table, int userId) {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id = ?", Integer.class, userId);
	}

	private String column(String column, int userId) {
		return jdbcTemplate.queryForObject("SELECT " + column + "::text FROM users WHERE id = ?", String.class, userId);
	}

	private static <T> T await(Future<T> future) {
		try {
			return future.get();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}
}
