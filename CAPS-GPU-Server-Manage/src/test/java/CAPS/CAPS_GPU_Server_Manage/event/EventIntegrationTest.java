package CAPS.CAPS_GPU_Server_Manage.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.event.repository.EventRepository;
import CAPS.CAPS_GPU_Server_Manage.event.service.CreditLowJob;
import CAPS.CAPS_GPU_Server_Manage.event.service.EventService;
import CAPS.CAPS_GPU_Server_Manage.event.service.NodeMonitorJob;
import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceService;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceTimeoutJob;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;
import jakarta.persistence.EntityManager;

/**
 * 이벤트 기록, 관리자의 이벤트 피드, 내 알림을 실제 PostgreSQL에서 확인한다. Runner가 아직 없어 인스턴스의 이벤트는 요청 무응답 처리와 강제 종료로 만든다.
 * 테이블은 여러 테스트가 함께 사용하므로, 테스트마다 자기가 만든 계정, 장비, 인스턴스의 데이터만 확인한다.
 * 스케줄 작업(NodeMonitorJob, CreditLowJob)은 테스트 중에도 애플리케이션 안에서 주기적으로 실행된다. 이 작업과 같은 장비나 사용자를 두고 충돌하지 않도록,
 * 스케줄 작업의 테스트는 커밋하지 않는 트랜잭션 안에서 실행한다(트랜잭션 외부에서는 이 테스트가 넣은 행이 보이지 않는다).
 */
class EventIntegrationTest extends IntegrationTestSupport {

	private static final String ME = "/api/v1/users/me";
	private static final String NOTIFICATIONS = "/api/v1/notifications";
	private static final String EVENTS = "/api/v1/admin/events";
	private static final String INSTANCES = "/api/v1/instances";
	private static final String ADMIN_INSTANCES = "/api/v1/admin/instances";

	@Autowired
	private InstanceRepository instanceRepository;

	@Autowired
	private InstanceService instanceService;

	@Autowired
	private EventRepository eventRepository;

	@Autowired
	private EventService eventService;

	@Autowired
	private NodeMonitorJob nodeMonitorJob;

	@Autowired
	private CAPS.CAPS_GPU_Server_Manage.outage.service.OutageService outageService;

	@Autowired
	private CAPS.CAPS_GPU_Server_Manage.credit.service.CreditService creditService;

	@Autowired
	private AppProperties properties;

	@Autowired
	private EntityManager entityManager;

	@Test
	@DisplayName("시작 실패와 강제 종료는 소유자에게 알림으로 남고, 읽지 않은 알림 수는 모두 읽음으로 처리하면 0이 된다")
	void notificationsStayUnreadUntilRead() throws Exception {
		insertUser("evtadmin1", "ADMIN", "ACTIVE", false);
		insertUser("evtowner", "RESEARCHER", "ACTIVE", false);
		insertUser("evtother", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("evtadmin1", PASSWORD));
		String owner = accessToken(login("evtowner", PASSWORD));
		String other = accessToken(login("evtother", PASSWORD));
		Stage stage = openNode("notify");
		int tier = createTier(admin, "evt-notify.micro", stage.gpuId());

		// 처음에는 알림이 없다
		call(owner, get(ME)).andExpect(jsonPath("$.unreadNotifications").value(0));
		call(owner, get(NOTIFICATIONS))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.unreadCount").value(0))
				.andExpect(jsonPath("$.totalElements").value(0));

		// Runner가 가져가지 않은 요청이 시작 실패로 처리되면 소유자에게 정해 둔 문장으로 알림을 전달한다
		int failed = idOf(create(owner, tier, stage.imageId(), null).andExpect(status().isCreated()));
		timeoutJobAfter(Duration.ofSeconds(properties.runner().requestTimeoutSeconds() + 1)).run();
		call(owner, get(ME)).andExpect(jsonPath("$.unreadNotifications").value(1));
		call(owner, get(NOTIFICATIONS))
				.andExpect(jsonPath("$.unreadCount").value(1))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].type").value("INSTANCE_START_FAILED"))
				.andExpect(jsonPath("$.content[0].severity").value("CRITICAL"))
				.andExpect(jsonPath("$.content[0].message").value("인스턴스를 시작하지 못했습니다. 장비가 응답하지 않았습니다."))
				.andExpect(jsonPath("$.content[0].instance.id").value(failed))
				.andExpect(jsonPath("$.content[0].instance.name").value(nullValue()))
				.andExpect(jsonPath("$.content[0].instance.sshUsername").value("evtowner"))
				.andExpect(jsonPath("$.content[0].unread").value(true))
				.andExpect(jsonPath("$.content[0].createdAt").isNotEmpty())
				.andExpect(jsonPath("$.content[0].payload").doesNotExist());
		// 다른 사용자의 알림은 보이지 않는다
		call(other, get(ME)).andExpect(jsonPath("$.unreadNotifications").value(0));
		call(other, get(NOTIFICATIONS)).andExpect(jsonPath("$.totalElements").value(0));

		// 모두 읽음: 알림은 남고 읽지 않은 알림 수만 0이 된다
		call(owner, post(NOTIFICATIONS + "/read")).andExpect(status().isNoContent());
		call(owner, get(ME)).andExpect(jsonPath("$.unreadNotifications").value(0));
		call(owner, get(NOTIFICATIONS))
				.andExpect(jsonPath("$.unreadCount").value(0))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].unread").value(false));
		call(owner, get(NOTIFICATIONS).param("unreadOnly", "true"))
				.andExpect(jsonPath("$.totalElements").value(0));

		// 강제 종료: 관리자가 입력한 사유가 알림의 문장에 포함된다. 사용자가 직접 종료한 경우는 알림 대상이 아니다
		int forced = idOf(create(owner, tier, stage.imageId(), "idle").andExpect(status().isCreated()));
		int stopped = idOf(create(owner, tier, stage.imageId(), "mine").andExpect(status().isCreated()));
		call(admin, post(ADMIN_INSTANCES + "/{id}/force-stop", forced), "{\"reason\": \" 장시간 유휴 상태 \"}")
				.andExpect(status().isAccepted());
		call(owner, delete(INSTANCES + "/{id}", stopped)).andExpect(status().isAccepted());
		call(owner, get(ME)).andExpect(jsonPath("$.unreadNotifications").value(1));
		call(owner, get(NOTIFICATIONS).param("unreadOnly", "true"))
				.andExpect(jsonPath("$.unreadCount").value(1))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].type").value("INSTANCE_FORCE_STOPPED"))
				.andExpect(jsonPath("$.content[0].severity").value("WARNING"))
				.andExpect(jsonPath("$.content[0].message").value("관리자가 인스턴스를 종료했습니다. 사유: 장시간 유휴 상태"))
				.andExpect(jsonPath("$.content[0].instance.id").value(forced))
				.andExpect(jsonPath("$.content[0].instance.name").value("idle"))
				.andExpect(jsonPath("$.content[0].instance.sshUsername").value("evtowner-idle"));
		// 전체 목록은 최신순이고 읽은 알림과 읽지 않은 알림을 모두 포함한다
		call(owner, get(NOTIFICATIONS))
				.andExpect(jsonPath("$.content[*].type").value(contains("INSTANCE_FORCE_STOPPED", "INSTANCE_START_FAILED")))
				.andExpect(jsonPath("$.content[*].unread").value(contains(true, false)));
	}

	@Test
	@DisplayName("가입 신청과 인스턴스의 이벤트가 관리자 피드에 남고 종류, 심각도, 장비, 인스턴스로 필터링할 수 있다")
	void adminFeedShowsAndFilters() throws Exception {
		insertUser("evtadmin2", "ADMIN", "ACTIVE", false);
		insertUser("evtfeed", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("evtadmin2", PASSWORD));
		String researcher = accessToken(login("evtfeed", PASSWORD));

		// 가입 신청: 대상 사용자는 비워 두고 신청자의 학번과 이름을 문장과 상세 정보에 넣는다
		mockMvc.perform(json(post("/api/v1/auth/signup"),
				Map.of("studentNo", "evtsignup", "name", "신청 확인", "password", PASSWORD, "consent", true)).with(request -> {
					request.setRemoteAddr("203.0.113.41");
					return request;
				})).andExpect(status().isCreated());
		String signup = "$.content[?(@.payload.studentNo == 'evtsignup')]";
		call(admin, get(EVENTS).param("type", "USER_SIGNUP_REQUESTED").param("size", "100"))
				.andExpect(status().isOk())
				.andExpect(jsonPath(signup, hasSize(1)))
				.andExpect(jsonPath(signup + ".severity").value(contains("INFO")))
				.andExpect(jsonPath(signup + ".message").value(contains("가입 신청: evtsignup 신청 확인")))
				.andExpect(jsonPath(signup + ".payload.name").value(contains("신청 확인")))
				.andExpect(jsonPath(signup + ".user").value(contains(nullValue())))
				.andExpect(jsonPath("$.content[*].type").value(everyItem(is("USER_SIGNUP_REQUESTED"))));

		// 배치되지 않은 채 시작 실패가 된 인스턴스와, 카드에 배치되어 실행되다가 강제 종료된 인스턴스
		Stage stage = openNode("feed");
		int tier = createTier(admin, "evt-feed.micro", stage.gpuId());
		int failed = idOf(create(researcher, tier, stage.imageId(), null).andExpect(status().isCreated()));
		timeoutJobAfter(Duration.ofSeconds(properties.runner().requestTimeoutSeconds() + 1)).run();
		int forced = placeRunning("evtfeed", tier, stage, "run");
		call(admin, post(ADMIN_INSTANCES + "/{id}/force-stop", forced), "{\"reason\": \"점검\"}")
				.andExpect(status().isAccepted());

		// 인스턴스로 필터링한다. 소유자에게는 정해 둔 문장을 전달하고, 장비 쪽의 메시지는 상세 정보에만 담는다
		call(admin, get(EVENTS).param("instanceId", String.valueOf(failed)))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].type").value("INSTANCE_START_FAILED"))
				.andExpect(jsonPath("$.content[0].severity").value("CRITICAL"))
				.andExpect(jsonPath("$.content[0].message").value("인스턴스를 시작하지 못했습니다. 장비가 응답하지 않았습니다."))
				.andExpect(jsonPath("$.content[0].node").value(nullValue()))
				.andExpect(jsonPath("$.content[0].instance.id").value(failed))
				.andExpect(jsonPath("$.content[0].instance.sshUsername").value("evtfeed"))
				.andExpect(jsonPath("$.content[0].user.id").value(userId("evtfeed")))
				.andExpect(jsonPath("$.content[0].user.studentNo").value("evtfeed"))
				.andExpect(jsonPath("$.content[0].payload.endReason").value("RUNNER_TIMEOUT"))
				.andExpect(jsonPath("$.content[0].payload.endMessage").isNotEmpty());
		// 장비와 심각도로 필터링한다. 인스턴스의 이벤트에는 인스턴스가 배치된 장비가 기록된다
		call(admin, get(EVENTS).param("nodeId", String.valueOf(stage.nodeId())).param("severity", "WARNING"))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].type").value("INSTANCE_FORCE_STOPPED"))
				.andExpect(jsonPath("$.content[0].message").value("관리자가 인스턴스를 종료했습니다. 사유: 점검"))
				.andExpect(jsonPath("$.content[0].node.id").value(stage.nodeId()))
				.andExpect(jsonPath("$.content[0].node.name").value("evt-feed"))
				.andExpect(jsonPath("$.content[0].instance.name").value("run"))
				.andExpect(jsonPath("$.content[0].user.studentNo").value("evtfeed"))
				.andExpect(jsonPath("$.content[0].payload.adminId").value(userId("evtadmin2")));
		call(admin, get(EVENTS).param("nodeId", String.valueOf(stage.nodeId())).param("severity", "INFO"))
				.andExpect(jsonPath("$.totalElements").value(0));
		// 종류는 여러 개를 지정할 수 있다
		call(admin, get(EVENTS).param("instanceId", String.valueOf(failed)).param("type", "INSTANCE_FORCE_STOPPED"))
				.andExpect(jsonPath("$.totalElements").value(0));
		call(admin, get(EVENTS).param("instanceId", String.valueOf(failed))
				.param("type", "INSTANCE_FORCE_STOPPED", "INSTANCE_START_FAILED"))
				.andExpect(jsonPath("$.totalElements").value(1));
		call(admin, get(EVENTS).param("type", "NO_SUCH_TYPE")).andExpect(status().isBadRequest());
		call(researcher, get(EVENTS)).andExpect(status().isForbidden());

		// 실행 중 상태로 넣어 둔 인스턴스가 과금 중으로 남지 않게 종료됨으로 바꾼다
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE id = ?", forced);
	}

	@Test
	@Transactional
	@DisplayName("보고가 끊긴 장비에 NODE_OFFLINE을 한 번만 남기고, 보고가 재개되면 NODE_ONLINE을 한 번 남긴다")
	void heartbeatWatchRecordsEachChangeOnce() {
		int offlineSeconds = properties.node().offlineSeconds();
		int watched = insertNode("evt-watch", "ACTIVE", null, 8);
		// 측정 중인 장비는 감시하지 않는다
		int pending = insertNode("evt-watch-pending", "PENDING", null, 8);
		heartbeatSecondsAgo(pending, offlineSeconds + 30);

		// 보고가 오고 있으면 아무것도 남기지 않는다
		nodeMonitorJob.run();
		assertThat(nodeEvents(watched)).isEmpty();

		// 보고가 끊기면 한 번 남기고, 계속 끊겨 있어도 더 남기지 않는다
		heartbeatSecondsAgo(watched, offlineSeconds + 30);
		nodeMonitorJob.run();
		nodeMonitorJob.run();
		assertThat(nodeEvents(watched)).containsExactly("NODE_OFFLINE");
		assertThat(jdbcTemplate.queryForMap("SELECT severity, message, user_id FROM event WHERE node_id = ?", watched))
				.containsEntry("severity", "CRITICAL")
				.containsEntry("message", "evt-watch 보고 끊김: %d초 넘게 보고 없음".formatted(offlineSeconds))
				.containsEntry("user_id", null);

		// 보고가 재개되면 한 번 남기고, 그 뒤로는 남기지 않는다
		heartbeatSecondsAgo(watched, 0);
		nodeMonitorJob.run();
		nodeMonitorJob.run();
		assertThat(nodeEvents(watched)).containsExactly("NODE_OFFLINE", "NODE_ONLINE");
		assertThat(nodeEvents(pending)).isEmpty();
	}

	@Test
	@Transactional
	@DisplayName("크레딧이 1시간 안에 소진되는 사용자에게 CREDIT_LOW를 남기고, 24시간 안에는 다시 남기지 않는다")
	void creditLowIsNotifiedOncePerDay() {
		insertUser("evtlow", "RESEARCHER", "ACTIVE", false);
		insertUser("evtrich", "RESEARCHER", "ACTIVE", false);
		// 요율 50으로 30분째 실행 중이라 지금까지의 사용분은 25다. 잔액 40이면 추정 잔액 15로 0.3시간이 남고, 잔액이 넉넉한 사용자는 며칠이 남는다
		int tierId = jdbcTemplate.queryForObject("INSERT INTO tier (name, usable_mib, disk_quota_gb, credit_per_hour) "
				+ "VALUES ('evt-low.micro', 1664, 100, 50) RETURNING id", Integer.class);
		int imageId = insertImage("low");
		charge("evtlow", "40", tierId, imageId);
		charge("evtrich", "100000", tierId, imageId);

		creditLowJobAfter(Duration.ZERO).run();
		assertThat(creditLowMessages("evtlow")).containsExactly("크레딧이 1시간 안에 소진됩니다.");
		assertThat(creditLowMessages("evtrich")).isEmpty();

		// 여전히 부족해도 24시간 안에는 다시 남기지 않는다
		creditLowJobAfter(Duration.ZERO).run();
		creditLowJobAfter(Duration.ofHours(23)).run();
		assertThat(creditLowMessages("evtlow")).hasSize(1);

		// 24시간이 지나면 다시 알린다
		creditLowJobAfter(Duration.ofHours(25)).run();
		assertThat(creditLowMessages("evtlow")).hasSize(2);
		assertThat(creditLowMessages("evtrich")).isEmpty();
	}

	/** 운영 중이고 온라인인 장비 한 대와 카드 한 장, 이미지 하나 */
	private record Stage(int nodeId, int gpuId, int imageId) {
	}

	private Stage openNode(String key) {
		int nodeId = insertNode("evt-" + key, "ACTIVE", null, 8);
		int gpuId = insertGpu(nodeId, insertGpuModel("시험 2060 SUPER (evt-" + key + ")", 8191, 160, 64), 0, 7784);
		return new Stage(nodeId, gpuId, insertImage(key));
	}

	private int insertImage(String key) {
		return jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) "
				+ "VALUES (?, 'RUNTIME', 'registry.test.example/evt:1') RETURNING id", Integer.class, "이벤트 시험 " + key);
	}

	/** 티어를 API로 만들면서 카드에 자리 넷을 둔다. */
	private int createTier(String admin, String name, int gpuId) throws Exception {
		return idOf(call(admin, post("/api/v1/admin/tiers"),
				"{\"name\": \"%s\", \"usableMib\": 1664, \"diskQuotaGb\": 100, \"creditPerHour\": 4, \"gpuId\": %d, \"slots\": 4}"
						.formatted(name, gpuId))
				.andExpect(status().isCreated()));
	}

	private ResultActions create(String token, int tierId, int imageId, String name) throws Exception {
		return call(token, post(INSTANCES), "{\"tierId\": %d, \"imageId\": %d, \"name\": %s}".formatted(tierId, imageId,
				name == null ? "null" : "\"" + name + "\""));
	}

	/** 카드에 배치되어 실행 중인 인스턴스를 직접 넣고 id를 반환한다. Runner의 배치 보고와 실행 보고를 받았을 때의 처리를 대신한다. */
	private int placeRunning(String studentNo, int tierId, Stage stage, String name) {
		return jdbcTemplate.queryForObject(
				"INSERT INTO instance (user_id, tier_id, image_id, gpu_id, name, ssh_username, status, usable_mib, "
						+ "vram_limit_mib, credit_per_hour, disk_quota_gb, image_reference, started_at) "
						+ "VALUES (?, ?, ?, ?, ?, ?, 'RUNNING', 1664, 1824, 4, 100, 'registry.test.example/evt:1', now()) "
						+ "RETURNING id",
				Integer.class, userId(studentNo), tierId, stage.imageId(), stage.gpuId(), name, studentNo + "-" + name);
	}

	/** 사용자의 정산된 잔액을 설정하고, 요율 50으로 30분 전부터 실행 중인 인스턴스 하나를 넣는다. */
	private void charge(String studentNo, String balance, int tierId, int imageId) {
		jdbcTemplate.update("UPDATE users SET credit_balance = ?::numeric WHERE student_no = ?", balance, studentNo);
		jdbcTemplate.update("INSERT INTO instance (user_id, tier_id, image_id, ssh_username, status, usable_mib, "
				+ "credit_per_hour, disk_quota_gb, image_reference, started_at) VALUES (?, ?, ?, ?, 'RUNNING', 1664, 50, 100, "
				+ "'registry.test.example/evt:1', now() - interval '30 minutes')",
				userId(studentNo), tierId, imageId, studentNo);
	}

	/** later만큼 시간이 지난 것처럼 실행하는 요청 무응답 처리 */
	private InstanceTimeoutJob timeoutJobAfter(Duration later) {
		return new InstanceTimeoutJob(instanceRepository, instanceService, properties,
				Clock.offset(Clock.systemUTC(), later));
	}

	/** later만큼 시간이 지난 것처럼 실행하는 크레딧 점검 */
	private CreditLowJob creditLowJobAfter(Duration later) {
		return new CreditLowJob(eventRepository, eventService, Clock.offset(Clock.systemUTC(), later), outageService, creditService);
	}

	/**
	 * 장비의 마지막 보고 시각을 seconds초 전으로 바꾼다. 같은 트랜잭션에서 이미 조회한 장비가 이전 값으로 남지 않게 영속성 컨텍스트를 비운다
	 * (스케줄 작업은 평소에 트랜잭션 외부에서 실행되어 매번 새로 조회한다).
	 */
	private void heartbeatSecondsAgo(int nodeId, int seconds) {
		setHeartbeatSecondsAgo(nodeId, seconds);
		entityManager.clear();
	}

	/** 장비의 이벤트 종류. 남긴 순서대로 반환한다 */
	private List<String> nodeEvents(int nodeId) {
		return jdbcTemplate.queryForList("SELECT type FROM event WHERE node_id = ? ORDER BY id", String.class, nodeId);
	}

	private List<String> creditLowMessages(String studentNo) {
		return jdbcTemplate.queryForList(
				"SELECT message FROM event WHERE user_id = ? AND type = 'CREDIT_LOW' ORDER BY id", String.class,
				userId(studentNo));
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request) throws Exception {
		return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
		return call(token, request.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static int idOf(ResultActions created) throws Exception {
		return JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.id");
	}
}
