package CAPS.CAPS_GPU_Server_Manage.instance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.global.config.AppProperties;
import CAPS.CAPS_GPU_Server_Manage.instance.repository.InstanceRepository;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceService;
import CAPS.CAPS_GPU_Server_Manage.instance.service.InstanceTimeoutJob;
import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * 인스턴스 API(생성, 종료, 강제 종료, 목록)와 요청 무응답 처리를 실제 PostgreSQL에서 확인한다.
 * Runner 보고 처리가 아직 없어, API만으로는 상태가 접수(REQUESTED)와 종료 중(STOPPING)까지만 바뀐다. 카드에 배치된 인스턴스가 필요한 테스트에서는 직접 넣는다.
 * 테이블은 여러 테스트가 함께 사용하므로, 테스트마다 자기가 만든 장비, 티어, 인스턴스의 id로만 확인한다.
 * 숫자는 RTX 2060 SUPER의 예(풀 7,784, 손실 160, 여유분 64)를 따른다.
 */
class InstanceIntegrationTest extends IntegrationTestSupport {

	private static final String INSTANCES = "/api/v1/instances";
	private static final String ADMIN_INSTANCES = "/api/v1/admin/instances";
	private static final String ADMIN_TIERS = "/api/v1/admin/tiers";
	private static final String ADMIN_GPUS = "/api/v1/admin/gpus";
	private static final String NODES = "/api/v1/admin/nodes";

	@Autowired
	private InstanceRepository instanceRepository;

	@Autowired
	private InstanceService instanceService;

	@Autowired
	private AppProperties properties;

	@Test
	@DisplayName("같은 사용자의 생성 요청이 동시에 와도 동시 인스턴스 상한(연구자 3개)을 넘지 않는다")
	void concurrentCreatesStayWithinLimit() throws Exception {
		insertUser("instadmin1", "ADMIN", "ACTIVE", false);
		insertUser("instlimit", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("instadmin1", PASSWORD));
		String researcher = accessToken(login("instlimit", PASSWORD));
		Stage stage = openNode("limit", 8);
		int tier = createTier(admin, "inst-limit.micro", 1664, false, stage.gpuId(), 4);

		List<String> names = List.of("run0", "run1", "run2", "run3", "run4");
		List<MockHttpServletResponse> responses = together(names.stream()
				.<Request>map(name -> () -> create(researcher, tier, stage.imageId(), name))
				.toList());

		assertThat(responses.stream().map(MockHttpServletResponse::getStatus))
				.containsExactlyInAnyOrder(201, 201, 201, 409, 409);
		assertThat(codesOfRejected(responses)).containsOnly("INSTANCE_LIMIT_EXCEEDED");
		assertThat(activeCount("instlimit")).isEqualTo(3);
	}

	@Test
	@DisplayName("같은 이름의 생성 요청이 동시에 와도 하나만 만들어진다")
	void concurrentSameNameCreatesYieldOne() throws Exception {
		insertUser("instadmin2", "ADMIN", "ACTIVE", false);
		insertUser("instname", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("instadmin2", PASSWORD));
		String researcher = accessToken(login("instname", PASSWORD));
		Stage stage = openNode("name", 8);
		int tier = createTier(admin, "inst-name.micro", 1664, false, stage.gpuId(), 4);

		List<Request> requests = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			requests.add(() -> create(researcher, tier, stage.imageId(), "llm"));
		}
		List<MockHttpServletResponse> responses = together(requests);

		assertThat(responses.stream().map(MockHttpServletResponse::getStatus))
				.containsExactlyInAnyOrder(201, 409, 409, 409, 409);
		assertThat(codesOfRejected(responses)).containsOnly("INSTANCE_NAME_DUPLICATED");
		assertThat(activeCount("instname")).isEqualTo(1);
		// 이름이 다르면 만들 수 있다. 이름이 없는 기본 인스턴스의 접속 이름은 학번이다
		create(researcher, tier, stage.imageId(), null)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.sshUsername").value("instname"));
	}

	@Test
	@DisplayName("수강생은 실습 티어만 선택할 수 있고 인스턴스는 하나까지다. 만든 인스턴스는 접수 상태로 반환되고, 만들 때 복사한 사양은 티어와 이미지를 수정해도 그대로다")
	void studentPicksPracticeTierOnly() throws Exception {
		insertUser("instadmin3", "ADMIN", "ACTIVE", false);
		insertUser("inststudent", "STUDENT", "ACTIVE", false);
		String admin = accessToken(login("instadmin3", PASSWORD));
		String student = accessToken(login("inststudent", PASSWORD));
		Stage stage = openNode("student", 8);
		int research = createTier(admin, "inst-stu.small", 3648, false, stage.gpuId(), 1);
		int practice = createTier(admin, "inst-stu.micro", 1664, true, stage.gpuId(), 2);
		try {
			create(student, research, stage.imageId(), null)
					.andExpect(status().isForbidden())
					.andExpect(jsonPath("$.code").value("TIER_NOT_ALLOWED"));

			// 입력이 잘못된 요청: 없는 티어, 없는 이미지, 형식이 맞지 않는 이름
			create(student, 999999, stage.imageId(), null).andExpect(status().isBadRequest());
			create(student, practice, 999999, null).andExpect(status().isBadRequest());
			create(student, practice, stage.imageId(), "Bad_Name")
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.fieldErrors[0].field").value("name"));
			assertThat(activeCount("inststudent")).isZero();

			// 실습 티어는 선택할 수 있다. 티어의 크기와 요율이 복사되고, 접속 방법은 실행 중이 되어야 반환된다
			String created = create(student, practice, stage.imageId(), "lab1")
					.andExpect(status().isCreated())
					.andExpect(header().string(HttpHeaders.LOCATION, matchesPattern("/api/v1/instances/\\d+")))
					.andExpect(jsonPath("$.name").value("lab1"))
					.andExpect(jsonPath("$.sshUsername").value("inststudent-lab1"))
					.andExpect(jsonPath("$.status").value("REQUESTED"))
					.andExpect(jsonPath("$.endReason").value((Object) null))
					.andExpect(jsonPath("$.tier.id").value(practice))
					.andExpect(jsonPath("$.tier.name").value("inst-stu.micro"))
					.andExpect(jsonPath("$.image.id").value(stage.imageId()))
					.andExpect(jsonPath("$.usableMib").value(1664))
					.andExpect(jsonPath("$.diskQuotaGb").value(100))
					.andExpect(content().string(containsString("\"creditPerHour\":4.00")))
					.andExpect(content().string(containsString("\"accruedCredit\":0.00")))
					.andExpect(jsonPath("$.tools.jupyter").value(true))
					.andExpect(jsonPath("$.tools.tensorboard").value(false))
					.andExpect(jsonPath("$.sshCommand").value((Object) null))
					.andExpect(jsonPath("$.connection").value((Object) null))
					.andExpect(jsonPath("$.jupyterToken").doesNotExist())
					.andReturn().getResponse().getContentAsString();
			int instanceId = JsonPath.read(created, "$.id");
			assertThat(jdbcTemplate.queryForObject("SELECT jupyter_token FROM instance WHERE id = ?", String.class,
					instanceId)).matches("[0-9a-f]{64}");

			// 수강생은 하나까지만 실행할 수 있다
			create(student, practice, stage.imageId(), "lab2")
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("INSTANCE_LIMIT_EXCEEDED"));

			// 비활성화된 티어는 누구도 선택할 수 없다
			call(admin, patch(ADMIN_TIERS + "/{id}", practice), "{\"enabled\": false}").andExpect(status().isOk());
			create(student, practice, stage.imageId(), "lab2")
					.andExpect(status().isForbidden())
					.andExpect(jsonPath("$.code").value("TIER_NOT_ALLOWED"));

			// 티어의 디스크 할당량과 요율, 이미지의 주소를 수정해도, 이미 만든 인스턴스에 복사된 값은 그대로다
			call(admin, patch(ADMIN_TIERS + "/{id}", practice), "{\"diskQuotaGb\": 50, \"creditPerHour\": 9}")
					.andExpect(status().isOk());
			call(admin, patch("/api/v1/admin/images/{id}", stage.imageId()),
					"{\"reference\": \"registry.test.example/inst:2\"}").andExpect(status().isOk());
			mockMvc.perform(get(INSTANCES + "/{id}", instanceId).header(HttpHeaders.AUTHORIZATION, bearer(student)))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.diskQuotaGb").value(100))
					.andExpect(content().string(containsString("\"creditPerHour\":4.00")));
			assertThat(jdbcTemplate.queryForObject("SELECT image_reference FROM instance WHERE id = ?", String.class,
					instanceId)).isEqualTo("registry.test.example/inst:1");
		} finally {
			// 빈 자리가 있는 이 실습 티어가 다른 테스트의 수강생에게 미리 선택되는 티어(defaultTierId)가 되지 않도록 비활성화해 둔다
			jdbcTemplate.update("UPDATE tier SET enabled = FALSE WHERE id = ?", practice);
		}
	}

	@Test
	@DisplayName("Runner가 제한 시간 안에 가져가지 않은 요청은 시작 실패가 되고, 배치 전에 종료를 요청한 인스턴스는 종료됨이 된다")
	void unansweredRequestsEndAfterTimeout() throws Exception {
		insertUser("instadmin4", "ADMIN", "ACTIVE", false);
		insertUser("insttimeout", "RESEARCHER", "ACTIVE", false);
		insertUser("instother", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("instadmin4", PASSWORD));
		String researcher = accessToken(login("insttimeout", PASSWORD));
		String other = accessToken(login("instother", PASSWORD));
		Stage stage = openNode("timeout", 8);
		int tier = createTier(admin, "inst-timeout.micro", 1664, false, stage.gpuId(), 4);
		// 이름을 빈 문자열로 보내면 생략한 것과 같이 기본 인스턴스가 된다
		int waiting = idOf(create(researcher, tier, stage.imageId(), "")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.name").value((Object) null)));
		int stopped = idOf(create(researcher, tier, stage.imageId(), "old").andExpect(status().isCreated()));
		int forced = idOf(create(researcher, tier, stage.imageId(), "idle").andExpect(status().isCreated()));

		// 종료 접수: 종료 중이 되고, 다시 요청해도 그대로 202를 반환한다. 다른 사용자의 인스턴스를 요청하면 인스턴스가 없을 때와 똑같이 응답한다
		call(researcher, delete(INSTANCES + "/{id}", stopped))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.status").value("STOPPING"))
				.andExpect(jsonPath("$.endReason").value("USER_STOP"));
		call(researcher, delete(INSTANCES + "/{id}", stopped))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.status").value("STOPPING"));
		call(other, delete(INSTANCES + "/{id}", waiting)).andExpect(status().isNotFound());
		call(other, get(INSTANCES + "/{id}", waiting)).andExpect(status().isNotFound());
		call(admin, get(INSTANCES + "/{id}", waiting)).andExpect(status().isOk());

		// 강제 종료 접수: 사유가 있어야 하고 상태가 접수, 준비 중, 실행 중인 인스턴스만 강제 종료할 수 있다
		call(admin, post(ADMIN_INSTANCES + "/{id}/force-stop", forced), "{\"reason\": \"  \"}")
				.andExpect(status().isBadRequest());
		call(researcher, post(ADMIN_INSTANCES + "/{id}/force-stop", forced), "{\"reason\": \"시험\"}")
				.andExpect(status().isForbidden());
		call(admin, post(ADMIN_INSTANCES + "/{id}/force-stop", forced), "{\"reason\": \" 장시간 유휴 상태 \"}")
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.status").value("STOPPING"))
				.andExpect(jsonPath("$.endReason").value("ADMIN_STOP"))
				.andExpect(jsonPath("$.endMessage").value("장시간 유휴 상태"))
				.andExpect(jsonPath("$.user.studentNo").value("insttimeout"));
		call(admin, post(ADMIN_INSTANCES + "/{id}/force-stop", stopped), "{\"reason\": \"시험\"}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_INSTANCE_STATE"));
		// 관리자가 강제 종료한 인스턴스에 사용자가 다시 종료를 요청해도 사유는 바뀌지 않는다
		call(researcher, delete(INSTANCES + "/{id}", forced))
				.andExpect(status().isAccepted())
				.andExpect(jsonPath("$.endReason").value("ADMIN_STOP"));

		// 제한 시간(120초)이 지나기 전에는 아무것도 바뀌지 않는다
		timeoutJobAfter(Duration.ofSeconds(60)).run();
		assertThat(statusOf(waiting)).isEqualTo("REQUESTED");
		assertThat(statusOf(stopped)).isEqualTo("STOPPING");

		// 제한 시간이 지나면 접수 상태였던 인스턴스는 시작 실패로, 배치 전에 종료를 요청한 인스턴스는 그때 기록한 사유 그대로 종료됨으로 끝난다
		timeoutJobAfter(Duration.ofSeconds(121)).run();
		call(researcher, get(INSTANCES + "/{id}", waiting))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("FAILED"))
				.andExpect(jsonPath("$.endReason").value("RUNNER_TIMEOUT"))
				.andExpect(jsonPath("$.endMessage").isNotEmpty())
				.andExpect(jsonPath("$.endedAt").isNotEmpty())
				.andExpect(jsonPath("$.startedAt").value((Object) null))
				.andExpect(content().string(containsString("\"accruedCredit\":0.00")));
		call(researcher, get(INSTANCES + "/{id}", stopped))
				.andExpect(jsonPath("$.status").value("STOPPED"))
				.andExpect(jsonPath("$.endReason").value("USER_STOP"))
				.andExpect(jsonPath("$.endedAt").isNotEmpty());
		call(researcher, get(INSTANCES + "/{id}", forced))
				.andExpect(jsonPath("$.status").value("STOPPED"))
				.andExpect(jsonPath("$.endReason").value("ADMIN_STOP"))
				.andExpect(jsonPath("$.endMessage").value("장시간 유휴 상태"));

		// Runner가 보낸 메시지는 소유자에게 반환하지 않고 관리자에게만 반환한다. 관리자의 강제 종료 사유와 시간 초과 안내는 위에서처럼 소유자도 본다
		jdbcTemplate.update("UPDATE instance SET end_message = 'container exited (retry 3)' WHERE id = ?", stopped);
		call(researcher, get(INSTANCES + "/{id}", stopped)).andExpect(jsonPath("$.endMessage").value((Object) null));
		call(admin, get(INSTANCES + "/{id}", stopped))
				.andExpect(jsonPath("$.endMessage").value("container exited (retry 3)"));

		// 끝난 인스턴스는 종료 요청도 강제 종료 요청도 거절한다
		call(researcher, delete(INSTANCES + "/{id}", waiting))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_INSTANCE_STATE"));
		call(admin, post(ADMIN_INSTANCES + "/{id}/force-stop", waiting), "{\"reason\": \"시험\"}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_INSTANCE_STATE"));

		// 끝난 인스턴스의 이름을 다시 사용하면 새 인스턴스가 생긴다. 목록은 최신순이다
		int revived = idOf(create(researcher, tier, stage.imageId(), "old").andExpect(status().isCreated()));
		call(researcher, get(INSTANCES))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[*].id").value(contains(revived)))
				.andExpect(jsonPath("$.totalElements").value(1));
		// latest: 활성 인스턴스 전부와 이름별로 가장 최근에 끝난 인스턴스 하나. 같은 이름의 활성 인스턴스가 있으면 끝난 인스턴스는 제외된다
		call(researcher, get(INSTANCES).param("scope", "latest"))
				.andExpect(jsonPath("$.content[*].id").value(contains(revived, forced, waiting)))
				.andExpect(jsonPath("$.content[*].status").value(contains("REQUESTED", "STOPPED", "FAILED")));
		call(researcher, get(INSTANCES).param("scope", "all").param("size", "2"))
				.andExpect(jsonPath("$.content[*].id").value(contains(revived, forced)))
				.andExpect(jsonPath("$.totalElements").value(4))
				.andExpect(jsonPath("$.totalPages").value(2));
		call(researcher, get(INSTANCES).param("scope", "recent")).andExpect(status().isBadRequest());

		// 관리자의 목록: 사용자와 상태로 필터링한다. 배치되지 않은 인스턴스는 장비와 카드가 비어 있다
		call(admin, get(ADMIN_INSTANCES).param("userId", String.valueOf(userId("insttimeout")))
				.param("status", "FAILED", "STOPPED"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[*].id").value(contains(forced, stopped, waiting)))
				.andExpect(jsonPath("$.content[2].user.studentNo").value("insttimeout"))
				.andExpect(jsonPath("$.content[2].tier.id").value(tier))
				.andExpect(jsonPath("$.content[2].node").value((Object) null))
				.andExpect(jsonPath("$.content[2].gpu").value((Object) null))
				.andExpect(jsonPath("$.content[2].vramLimitMib").value((Object) null));
		call(researcher, get(ADMIN_INSTANCES)).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("카드에 배치된 활성 인스턴스만큼 사용 중인 자리, 빈 자리, 배정량이 바뀌고, 사용 중인 자리는 줄일 수 없으며 재측정도 거절된다")
	void placedInstancesMoveTheCounts() throws Exception {
		insertUser("instadmin5", "ADMIN", "ACTIVE", false);
		insertUser("instcount", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("instadmin5", PASSWORD));
		String researcher = accessToken(login("instcount", PASSWORD));
		// 장비의 동시 인스턴스 상한은 2다. 카드에는 small 1자리와 micro 2자리를 둔다
		Stage stage = openNode("count", 2);
		int small = createTier(admin, "inst-count.small", 3648, false, stage.gpuId(), 1);
		int micro = createTier(admin, "inst-count.micro", 1664, false, stage.gpuId(), 2);
		String node = "$[?(@.id == " + stage.nodeId() + ")]";
		call(admin, get(NODES))
				.andExpect(jsonPath(node + ".activeInstances").value(contains(0)))
				.andExpect(jsonPath(node + ".capacity[*].available").value(contains(1, 2)));

		// micro 자리에 하나가 배치됐다(메모리 제한값 1,824 = 1,664 + 손실 160. 필요량은 여유분 64를 더한 1,888)
		int first = place("instcount", micro, stage, null, "RUNNING", 1664, 1824, 25);
		call(admin, get(NODES))
				.andExpect(jsonPath(node + ".activeInstances").value(contains(1)))
				.andExpect(jsonPath(node + ".gpus[0].allocatedMib").value(contains(1888)))
				.andExpect(jsonPath(node + ".gpus[0].allocatedPct").value(contains(24.3)))
				.andExpect(jsonPath(node + ".gpus[0].tiers[*].used").value(contains(0, 1)))
				.andExpect(jsonPath(node + ".capacity[*].used").value(contains(0, 1)))
				.andExpect(jsonPath(node + ".capacity[*].available").value(contains(1, 1)));
		// 실행 중인 인스턴스의 접속 방법은 소유자에게만 반환한다. 웹 도구 접속 토큰이 들어 있어, 관리자에게는 빼고 반환한다
		call(researcher, get(INSTANCES + "/{id}", first))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.sshCommand").value("ssh instcount@gpu.test.example"))
				.andExpect(jsonPath("$.connection.sshConfig").isNotEmpty())
				// 노트북 주소는 노트북 터널이 있는 인스턴스에만 있다(NotebookIntegrationTest). 이 인스턴스는 터널 없이 넣었다
				.andExpect(jsonPath("$.connection.jupyterUrl").doesNotExist());
		// GPU 서버가 제때 보고하면 true, 연락이 끊기면 false(인스턴스 상태는 그대로)
		setHeartbeatSecondsAgo(stage.nodeId(), 1);
		call(researcher, get(INSTANCES + "/{id}", first))
				.andExpect(jsonPath("$.serverResponding").value(true))
				.andExpect(jsonPath("$.serverLastSeenAt").isNotEmpty());
		setHeartbeatSecondsAgo(stage.nodeId(), 3600);
		call(researcher, get(INSTANCES + "/{id}", first))
				.andExpect(jsonPath("$.status").value("RUNNING"))
				.andExpect(jsonPath("$.serverResponding").value(false));
		call(researcher, get(INSTANCES).param("scope", "active"))
				.andExpect(jsonPath("$.content[?(@.id == " + first + ")].serverResponding").value(contains(false)));
		setHeartbeatSecondsAgo(stage.nodeId(), 1);
		call(admin, get(INSTANCES + "/{id}", first))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("RUNNING"))
				.andExpect(jsonPath("$.sshCommand").value((Object) null))
				.andExpect(jsonPath("$.connection").value((Object) null));

		// small 자리에도 하나가 배치됐다. 종료 중인 인스턴스도 끝나기 전까지는 자리를 차지한다
		int second = place("instcount", small, stage, "big", "STOPPING", 3648, 3808, null);
		// micro 자리가 하나 남았지만 장비의 상한 2가 찼으므로 빈 자리는 0이다
		call(admin, get(NODES))
				.andExpect(jsonPath(node + ".activeInstances").value(contains(2)))
				.andExpect(jsonPath(node + ".gpus[0].allocatedMib").value(contains(5760)))
				.andExpect(jsonPath(node + ".gpus[0].tiers[*].used").value(contains(1, 1)))
				.andExpect(jsonPath(node + ".capacity[*].total").value(contains(1, 2)))
				.andExpect(jsonPath(node + ".capacity[*].used").value(contains(1, 1)))
				.andExpect(jsonPath(node + ".capacity[*].available").value(contains(0, 0)));
		call(researcher, get("/api/v1/tiers"))
				.andExpect(jsonPath("$.tiers[?(@.id == " + micro + ")].totalSlots").value(contains(2)))
				.andExpect(jsonPath("$.tiers[?(@.id == " + micro + ")].availableSlots").value(contains(0)));
		create(researcher, micro, stage.imageId(), "more")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NO_CAPACITY"));

		// 그래픽카드 화면의 사용 중인 자리
		call(admin, get(ADMIN_GPUS).param("nodeId", String.valueOf(stage.nodeId())))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].allocatedMib").value(5760))
				.andExpect(jsonPath("$[0].allocatedPct").value(74.0))
				.andExpect(jsonPath("$[0].slices[*].instanceId").value(contains(first, second)))
				.andExpect(jsonPath("$[0].slices[*].status").value(contains("RUNNING", "STOPPING")))
				.andExpect(jsonPath("$[0].slices[*].sshUsername").value(contains("instcount", "instcount-big")))
				.andExpect(jsonPath("$[0].slices[*].tierName").value(contains("inst-count.micro", "inst-count.small")))
				.andExpect(jsonPath("$[0].slices[*].debitMib").value(contains(1888, 3872)))
				.andExpect(jsonPath("$[0].slices[*].sharePct").value(contains(24.3, 49.7)))
				.andExpect(jsonPath("$[0].slices[*].vramLimitMib").value(contains(1824, 3808)))
				.andExpect(jsonPath("$[0].slices[*].computeLimitPct").value(contains(25, null)))
				.andExpect(jsonPath("$[0].slices[0].user.studentNo").value("instcount"));

		// 사용자, 티어, 이미지의 활성 인스턴스 수와 관리자의 인스턴스 목록
		call(admin, get("/api/v1/admin/users").param("q", "instcount"))
				.andExpect(jsonPath("$.content[?(@.studentNo == 'instcount')].activeInstances").value(contains(2)));
		call(admin, get(ADMIN_TIERS))
				.andExpect(jsonPath("$[?(@.id == " + micro + ")].activeInstances").value(contains(1)))
				.andExpect(jsonPath("$[?(@.id == " + small + ")].activeInstances").value(contains(1)));
		call(admin, get("/api/v1/admin/images"))
				.andExpect(jsonPath("$[?(@.id == " + stage.imageId() + ")].activeInstances").value(contains(2)));
		call(admin, get(ADMIN_INSTANCES).param("nodeId", String.valueOf(stage.nodeId())))
				.andExpect(jsonPath("$.content[*].id").value(contains(second, first)))
				.andExpect(jsonPath("$.content[0].name").value("big"))
				.andExpect(jsonPath("$.content[0].node.id").value(stage.nodeId()))
				.andExpect(jsonPath("$.content[0].node.name").value("inst-count"))
				.andExpect(jsonPath("$.content[0].gpu.id").value(stage.gpuId()))
				.andExpect(jsonPath("$.content[0].gpu.deviceIndex").value(0))
				.andExpect(jsonPath("$.content[0].vramLimitMib").value(3808))
				.andExpect(jsonPath("$.content[1].computeLimitPct").value(25));
		call(admin, get(ADMIN_INSTANCES).param("nodeId", String.valueOf(stage.nodeId())).param("tierId",
				String.valueOf(micro)).param("status", "RUNNING"))
				.andExpect(jsonPath("$.content[*].id").value(contains(first)));

		// 사용 중인 자리 수보다 적게 줄이거나 카드에서 뺄 수 없다. 사용 중인 자리 수까지는 줄일 수 있다
		assign(admin, stage.gpuId(), entry(small, 1))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("GPU_TIER_IN_USE"));
		assign(admin, stage.gpuId(), entry(small, 1), entry(micro, 1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tiers[*].slots").value(contains(1, 1)))
				.andExpect(jsonPath("$.tiers[*].used").value(contains(1, 1)))
				.andExpect(jsonPath("$.slices", hasSize(2)));
		// 활성 인스턴스가 있는 장비는 다시 측정할 수 없다
		call(admin, post(NODES + "/{id}/calibrate", stage.nodeId()))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("NODE_NOT_EMPTY"));

		// 인스턴스가 종료되면 자리가 다시 비고 재측정도 할 수 있다
		jdbcTemplate.update("UPDATE instance SET status = 'STOPPED', ended_at = now() WHERE id IN (?, ?)", first, second);
		call(admin, get(NODES))
				.andExpect(jsonPath(node + ".activeInstances").value(contains(0)))
				.andExpect(jsonPath(node + ".gpus[0].allocatedMib").value(contains(0)))
				.andExpect(jsonPath(node + ".gpus[0].tiers[*].used").value(contains(0, 0)))
				.andExpect(jsonPath(node + ".capacity[*].available").value(contains(1, 1)));
		call(admin, post(NODES + "/{id}/calibrate", stage.nodeId())).andExpect(status().isAccepted());
	}

	/** 운영 중이고 온라인인 장비 한 대와 카드 한 장, 이미지 하나 */
	private record Stage(int nodeId, int gpuId, int imageId) {
	}

	private Stage openNode(String key, int maxInstances) {
		int nodeId = insertNode("inst-" + key, "ACTIVE", null, maxInstances);
		int gpuId = insertGpu(nodeId, insertGpuModel("시험 2060 SUPER (inst-" + key + ")", 8191, 160, 64), 0, 7784);
		int imageId = jdbcTemplate.queryForObject("INSERT INTO image (name, kind, reference) "
				+ "VALUES (?, 'RUNTIME', 'registry.test.example/inst:1') RETURNING id", Integer.class, "인스턴스 시험 " + key);
		return new Stage(nodeId, gpuId, imageId);
	}

	/** 티어를 API로 만들면서 카드에 자리를 둔다. 요율은 4다. */
	private int createTier(String admin, String name, int usableMib, boolean practice, int gpuId, int slots)
			throws Exception {
		return idOf(call(admin, post(ADMIN_TIERS),
				"{\"name\": \"%s\", \"usableMib\": %d, \"diskQuotaGb\": 100, \"creditPerHour\": 4, \"practice\": %s, "
						.formatted(name, usableMib, practice) + "\"gpuId\": %d, \"slots\": %d}".formatted(gpuId, slots))
				.andExpect(status().isCreated()));
	}

	private ResultActions create(String token, int tierId, int imageId, String name) throws Exception {
		return call(token, post(INSTANCES), "{\"tierId\": %d, \"imageId\": %d, \"name\": %s}".formatted(tierId, imageId,
				name == null ? "null" : "\"" + name + "\""));
	}

	/**
	 * 카드에 배치된 인스턴스를 직접 넣고 id를 반환한다. Runner의 배치 보고와 실행 보고를 받았을 때의 처리를 대신한다.
	 * vramLimitMib는 메모리 제한값(가용 크기 + 손실)이다.
	 */
	private int place(String studentNo, int tierId, Stage stage, String name, String status, int usableMib,
			int vramLimitMib, Integer computeLimitPct) {
		return jdbcTemplate.queryForObject(
				"INSERT INTO instance (user_id, tier_id, image_id, gpu_id, name, ssh_username, status, usable_mib, "
						+ "vram_limit_mib, compute_limit_pct, credit_per_hour, disk_quota_gb, image_reference, started_at) "
						+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 4, 100, 'registry.test.example/inst:1', now()) RETURNING id",
				Integer.class, userId(studentNo), tierId, stage.imageId(), stage.gpuId(), name,
				name == null ? studentNo : studentNo + "-" + name, status, usableMib, vramLimitMib, computeLimitPct);
	}

	/** later만큼 시간이 지난 것처럼 실행하는 요청 무응답 처리. 기다리지 않고 제한 시간이 지난 뒤의 동작을 확인한다 */
	private InstanceTimeoutJob timeoutJobAfter(Duration later) {
		return new InstanceTimeoutJob(instanceRepository, instanceService, properties,
				Clock.offset(Clock.systemUTC(), later));
	}

	private String statusOf(int instanceId) {
		return jdbcTemplate.queryForObject("SELECT status FROM instance WHERE id = ?", String.class, instanceId);
	}

	private int activeCount(String studentNo) {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM instance WHERE user_id = ? "
				+ "AND status IN ('REQUESTED', 'PROVISIONING', 'RUNNING', 'STOPPING')", Integer.class, userId(studentNo));
	}

	/** 동시에 보낼 요청 하나 */
	private interface Request {
		ResultActions send() throws Exception;
	}

	/** 여러 요청을 한꺼번에 보내고 응답을 모은다. */
	private List<MockHttpServletResponse> together(List<Request> requests) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(requests.size());
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<MockHttpServletResponse>> sent = new ArrayList<>();
			for (Request request : requests) {
				sent.add(pool.submit(() -> {
					start.await();
					return request.send().andReturn().getResponse();
				}));
			}
			start.countDown();
			List<MockHttpServletResponse> responses = new ArrayList<>();
			for (Future<MockHttpServletResponse> response : sent) {
				responses.add(response.get());
			}
			return responses;
		} finally {
			pool.shutdownNow();
		}
	}

	/** 거절된(201이 아닌) 응답의 오류 코드 */
	private static List<String> codesOfRejected(List<MockHttpServletResponse> responses) throws Exception {
		List<String> codes = new ArrayList<>();
		for (MockHttpServletResponse response : responses) {
			if (response.getStatus() != 201) {
				codes.add(JsonPath.read(response.getContentAsString(), "$.code"));
			}
		}
		return codes;
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request) throws Exception {
		return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
		return call(token, request.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	/** entries의 자리 구성대로 카드를 나눈다. */
	private ResultActions assign(String token, int gpuId, String... entries) throws Exception {
		return call(token, put(ADMIN_GPUS + "/{id}/tiers", gpuId), "{\"tiers\": [" + String.join(", ", entries) + "]}");
	}

	private static String entry(int tierId, int slots) {
		return "{\"tierId\": %d, \"slots\": %d}".formatted(tierId, slots);
	}

	private static int idOf(ResultActions created) throws Exception {
		return JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.id");
	}
}
