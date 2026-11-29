package CAPS.CAPS_GPU_Server_Manage.tier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;

import CAPS.CAPS_GPU_Server_Manage.support.IntegrationTestSupport;

/**
 * 카드 나누기, 티어, 사용자에게 표시되는 자리를 실제 PostgreSQL에서 확인한다.
 * 숫자는 RTX 2060 SUPER의 예(풀 7,784, 손실 160, 여유분 64)를 따른다.
 * 테이블은 여러 테스트가 함께 사용하므로, 테스트마다 자기가 만든 카드와 티어의 id로만 확인한다.
 * 실습 티어는 사용자에게 표시되는 자리를 확인하는 테스트(userSeatsAppearAfterOpen)에서만 만든다.
 * 수강생에게 미리 선택되는 티어(defaultTierId)가 다른 테스트의 티어가 되지 않게 하기 위해서다.
 */
class TierIntegrationTest extends IntegrationTestSupport {

	private static final String TIERS = "/api/v1/tiers";
	private static final String ADMIN_TIERS = "/api/v1/admin/tiers";
	private static final String ADMIN_GPUS = "/api/v1/admin/gpus";
	private static final String NODES = "/api/v1/admin/nodes";

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Test
	@DisplayName("카드 나누기: 풀에 들어가면 공간이 남아도 저장되고 연산 상한이 함께 반환된다. 풀을 초과하면 아무것도 바꾸지 않고 거절한다")
	void assignSavesOrRejects() throws Exception {
		insertUser("planadmin1", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("planadmin1", PASSWORD));
		int nodeId = insertNode("plan-node", "READY", null, 5);
		int gpuId = insertGpu(nodeId, insertGpuModel("시험 2060 SUPER (plan)", 8191, 160, 64), 0, 7784);
		int medium = createTier(admin, "plan.medium", 7616);
		int small = createTier(admin, "plan.small", 3648);
		int micro = createTier(admin, "plan.micro", 1664);

		// 티어 지정 창: 지정한 카드 기준의 필요량, 비율, 카드를 이 티어로만 채울 때 들어가는 수. gpuId를 지정하지 않으면 match가 없다
		call(admin, get(ADMIN_TIERS).param("gpuId", String.valueOf(gpuId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.id == " + micro + ")].match.needMib").value(contains(1888)))
				.andExpect(jsonPath("$[?(@.id == " + micro + ")].match.sharePct").value(contains(24.3)))
				.andExpect(jsonPath("$[?(@.id == " + micro + ")].match.maxSlots").value(contains(4)))
				.andExpect(jsonPath("$[?(@.id == " + micro + ")].match.slots").value(contains(0)))
				.andExpect(jsonPath("$[?(@.id == " + small + ")].match.maxSlots").value(contains(2)))
				.andExpect(jsonPath("$[?(@.id == " + medium + ")].match.needMib").value(contains(7840)))
				.andExpect(jsonPath("$[?(@.id == " + medium + ")].match.maxSlots").value(contains(0)));
		call(admin, get(ADMIN_TIERS))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[?(@.id == " + micro + ")].match").value(empty()))
				.andExpect(jsonPath("$[?(@.id == " + micro + ")].gpus[*]").value(empty()));
		call(admin, get(ADMIN_TIERS).param("gpuId", "999999")).andExpect(status().isNotFound());

		// micro 2 + small 1: 7,648MiB로 들어가고 136MiB가 남는다. 연산 상한은 small 50, micro 25다
		assign(admin, gpuId, entry(micro, 2), entry(small, 1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(gpuId))
				.andExpect(jsonPath("$.node.id").value(nodeId))
				.andExpect(jsonPath("$.node.status").value("READY"))
				.andExpect(jsonPath("$.node.online").value(true))
				.andExpect(jsonPath("$.poolMib").value(7784))
				.andExpect(jsonPath("$.plannedMib").value(7648))
				.andExpect(jsonPath("$.plannedPct").value(98.3))
				.andExpect(jsonPath("$.unplannedMib").value(136))
				.andExpect(jsonPath("$.allocatedMib").value(0))
				.andExpect(jsonPath("$.allocatedPct").value(0.0))
				.andExpect(jsonPath("$.tiers[*].id").value(contains(small, micro)))
				.andExpect(jsonPath("$.tiers[*].slots").value(contains(1, 2)))
				.andExpect(jsonPath("$.tiers[*].used").value(contains(0, 0)))
				.andExpect(jsonPath("$.tiers[*].needMib").value(contains(3872, 1888)))
				.andExpect(jsonPath("$.tiers[*].sharePct").value(contains(49.7, 24.3)))
				.andExpect(jsonPath("$.tiers[*].computeLimitPct").value(contains(50, 25)))
				.andExpect(jsonPath("$.tiers[*].computeBonusSlots").value(contains(0, 0)))
				.andExpect(jsonPath("$.slices", hasSize(0)));

		// small을 2개로 늘리면 11,520MiB가 되어 풀을 3,736MiB 초과한다. 저장된 자리는 그대로다
		assign(admin, gpuId, entry(micro, 2), entry(small, 2))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("GPU_PLAN_TOO_LARGE"))
				.andExpect(jsonPath("$.message").value(containsString("3,736MiB")));
		// 가용 7,616인 티어는 이 카드에 한 개도 들어가지 않는다(56MiB 초과)
		assign(admin, gpuId, entry(medium, 1))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("GPU_PLAN_TOO_LARGE"))
				.andExpect(jsonPath("$.message").value(containsString("56MiB")));
		assertThat(slotsOn(gpuId)).containsExactlyInAnyOrderEntriesOf(Map.of(micro, 2, small, 1));

		// 입력이 잘못된 요청과 없는 대상
		assign(admin, gpuId, entry(micro, 1), entry(micro, 1))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		assign(admin, gpuId, entry(micro, 0)).andExpect(status().isBadRequest());
		call(admin, put(ADMIN_GPUS + "/{id}/tiers", gpuId), "{}").andExpect(status().isBadRequest());
		assign(admin, gpuId, entry(999999, 1)).andExpect(status().isNotFound());
		assign(admin, 999999, entry(micro, 1)).andExpect(status().isNotFound());
		assertThat(slotsOn(gpuId)).containsExactlyInAnyOrderEntriesOf(Map.of(micro, 2, small, 1));

		// 본문이 카드의 자리 구성 전체다. small 하나만 보내면 micro는 빠지고, 자리가 하나뿐인 카드의 연산 상한은 100이다
		assign(admin, gpuId, entry(small, 1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.unplannedMib").value(3912))
				.andExpect(jsonPath("$.tiers[*].id").value(contains(small)))
				.andExpect(jsonPath("$.tiers[0].computeLimitPct").value(100));
		assertThat(slotsOn(gpuId)).containsExactlyInAnyOrderEntriesOf(Map.of(small, 1));

		// 그래픽카드 목록과 티어 목록에도 같은 값이 보인다
		call(admin, get(ADMIN_GPUS).param("nodeId", String.valueOf(nodeId)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].id").value(gpuId))
				.andExpect(jsonPath("$[0].model.name").value("시험 2060 SUPER (plan)"))
				.andExpect(jsonPath("$[0].tiers[0].id").value(small))
				.andExpect(jsonPath("$[0].slices", hasSize(0)));
		String share = "$[?(@.id == " + small + ")].gpus[0]";
		call(admin, get(ADMIN_TIERS))
				.andExpect(jsonPath(share + ".gpuModel").value(contains("시험 2060 SUPER (plan)")))
				.andExpect(jsonPath(share + ".gpuCount").value(contains(1)))
				.andExpect(jsonPath(share + ".slots").value(contains(1)))
				.andExpect(jsonPath(share + ".sharePct").value(contains(49.7)));

		// 새 티어를 만들면서 이 카드에 자리를 추가한다. 들어가지 않으면 티어도 만들지 않는다
		call(admin, post(ADMIN_TIERS),
				"{\"name\": \"plan.too-big\", \"usableMib\": 3700, \"diskQuotaGb\": 100, \"gpuId\": %d, \"slots\": 2}"
						.formatted(gpuId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("GPU_PLAN_TOO_LARGE"));
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM tier WHERE name = 'plan.too-big'", Integer.class))
				.isZero();
		call(admin, post(ADMIN_TIERS),
				"{\"name\": \"plan.nano\", \"color\": \"BLACK\", \"usableMib\": 800, \"diskQuotaGb\": 50, "
						+ "\"creditPerHour\": 2.5, \"gpuId\": %d, \"slots\": 3}".formatted(gpuId))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.color").value("BLACK"))
				.andExpect(jsonPath("$.computeMode").value("SHARE"))
				.andExpect(jsonPath("$.enabled").value(true))
				.andExpect(jsonPath("$.activeInstances").value(0))
				.andExpect(content().string(containsString("\"creditPerHour\":2.50")))
				.andExpect(jsonPath("$.gpus[0].slots").value(3))
				.andExpect(jsonPath("$.match").doesNotExist());
		assertThat(slotsOn(gpuId)).hasSize(2).containsEntry(small, 1);

		// 빈 배열이면 자리가 없는 카드가 된다. 다시 측정하는 중인 장비의 카드는 바꿀 수 없다
		assign(admin, gpuId)
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.plannedMib").value(0))
				.andExpect(jsonPath("$.unplannedMib").value(7784))
				.andExpect(jsonPath("$.tiers", hasSize(0)));
		jdbcTemplate.update("UPDATE node SET status = 'PENDING' WHERE id = ?", nodeId);
		assign(admin, gpuId, entry(small, 1))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_NODE_STATE"));
	}

	@Test
	@DisplayName("티어의 크기를 키웠을 때 자리가 풀을 초과하는 카드가 있으면 바꾸지 않는다. 들어가는 크기면 바뀌고 비율과 연산 상한도 함께 바뀐다")
	void resizeRejectedWhenACardWouldOverflow() throws Exception {
		insertUser("planadmin2", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("planadmin2", PASSWORD));
		int nodeId = insertNode("resize-node", "READY", null, 5);
		int model = insertGpuModel("시험 2060 SUPER (resize)", 8191, 160, 64);
		int tight = insertGpu(nodeId, model, 0, 7784);
		int roomy = insertGpu(nodeId, model, 1, 9000);
		int small = createTier(admin, "resize.small", 3648);
		int micro = createTier(admin, "resize.micro", 1664);
		assign(admin, tight, entry(micro, 2), entry(small, 1)).andExpect(status().isOk());
		assign(admin, roomy, entry(small, 1)).andExpect(status().isOk());

		// GPU 0은 136MiB가 남아 있고 자리마다 1MiB의 초과를 허용하므로, small은 139MiB까지 키울 수 있다. 140MiB로 키우면 풀을 4MiB 초과해 허용치를 넘는다
		call(admin, patch(ADMIN_TIERS + "/{id}", small), "{\"usableMib\": 3788, \"creditPerHour\": 9}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("GPU_PLAN_TOO_LARGE"))
				.andExpect(jsonPath("$.message").value(containsString("resize-node GPU 0(4MiB 초과)")))
				.andExpect(jsonPath("$.message").value(not(containsString("GPU 1"))));
		assertThat(jdbcTemplate.queryForMap("SELECT usable_mib, credit_per_hour::text AS rate FROM tier WHERE id = ?",
				small))
				.containsEntry("usable_mib", 3648)
				.containsEntry("rate", "0.00");

		// 들어가는 크기면 바뀐다. 모델별 비율은 풀이 가장 작은 카드 기준으로 구한다
		call(admin, patch(ADMIN_TIERS + "/{id}", small), "{\"usableMib\": 3787, \"creditPerHour\": 9}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.usableMib").value(3787))
				.andExpect(content().string(containsString("\"creditPerHour\":9.00")))
				.andExpect(jsonPath("$.gpus", hasSize(1)))
				.andExpect(jsonPath("$.gpus[0].gpuCount").value(2))
				.andExpect(jsonPath("$.gpus[0].slots").value(2))
				.andExpect(jsonPath("$.gpus[0].sharePct").value(51.5));
		// 카드의 필요량과 연산 상한도 새 크기로 계산된다(4,011 + 1,888 × 2 = 7,787. 51 · 24, 24 → 남은 1은 small이 받는다)
		call(admin, get(ADMIN_GPUS).param("nodeId", String.valueOf(nodeId)))
				.andExpect(jsonPath("$[0].id").value(tight))
				.andExpect(jsonPath("$[0].plannedMib").value(7787))
				.andExpect(jsonPath("$[0].unplannedMib").value(0))
				.andExpect(jsonPath("$[0].tiers[*].needMib").value(contains(4011, 1888)))
				.andExpect(jsonPath("$[0].tiers[*].computeLimitPct").value(contains(52, 24)));

		// 이름은 다른 티어와 겹칠 수 없다. 자기 이름 그대로는 허용한다
		call(admin, patch(ADMIN_TIERS + "/{id}", small), "{\"name\": \"resize.micro\"}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("TIER_NAME_DUPLICATED"));
		call(admin, post(ADMIN_TIERS), "{\"name\": \" resize.micro \", \"usableMib\": 100, \"diskQuotaGb\": 10}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("TIER_NAME_DUPLICATED"));
		call(admin, patch(ADMIN_TIERS + "/{id}", small), "{\"name\": \"resize.small\", \"computeMode\": \"UNLIMITED\"}")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.computeMode").value("UNLIMITED"));
		call(admin, patch(ADMIN_TIERS + "/{id}", 999999), "{\"enabled\": false}").andExpect(status().isNotFound());
	}

	@Test
	@DisplayName("사용자에게 표시되는 자리는 운영을 시작한 뒤에야 늘고, 보고가 끊기거나 비우는 중이면 0이 된다")
	void userSeatsAppearAfterOpen() throws Exception {
		insertUser("seatadmin", "ADMIN", "ACTIVE", false);
		insertUser("seatstudent", "STUDENT", "ACTIVE", false);
		insertUser("seatresearch", "RESEARCHER", "ACTIVE", false);
		String admin = accessToken(login("seatadmin", PASSWORD));
		String student = accessToken(login("seatstudent", PASSWORD));
		String researcher = accessToken(login("seatresearch", PASSWORD));
		int nodeId = insertNode("seat-node", "READY", null, 5);
		int gpuId = insertGpu(nodeId, insertGpuModel("시험 2060 SUPER (seat)", 8191, 160, 64), 0, 7784);
		int small = createTier(admin, "seat.small", 3648);
		int micro = idOf(call(admin, post(ADMIN_TIERS),
				"{\"name\": \"seat.micro\", \"usableMib\": 1664, \"diskQuotaGb\": 100, \"practice\": true}")
				.andExpect(status().isCreated()));
		int hidden = idOf(call(admin, post(ADMIN_TIERS),
				"{\"name\": \"seat.hidden\", \"usableMib\": 100, \"diskQuotaGb\": 100, \"enabled\": false}")
				.andExpect(status().isCreated()));
		assign(admin, gpuId, entry(micro, 2), entry(small, 1)).andExpect(status().isOk());

		// 운영 전(READY): 카드를 나눠 저장해도 사용자에게는 자리가 0으로 표시된다. 티어를 숨기지는 않는다
		expectSeats(researcher, small, 0, 0);
		expectSeats(researcher, micro, 0, 0);
		call(student, get(TIERS)).andExpect(jsonPath("$.defaultTierId").value((Object) null));

		// 운영 시작: 이때부터 자리가 표시된다
		call(admin, post(NODES + "/{id}/open", nodeId)).andExpect(status().isOk());
		expectSeats(researcher, small, 1, 1);
		expectSeats(researcher, micro, 2, 2);
		// 연구자에게는 미리 선택되는 티어(defaultTierId)가 없고, 카드와 연산 상한, 비활성화된 티어는 응답에 포함하지 않는다
		call(researcher, get(TIERS))
				.andExpect(jsonPath("$.defaultTierId").value((Object) null))
				.andExpect(jsonPath("$.tiers[*].id").value(not(hasItem(hidden))))
				.andExpect(jsonPath("$.tiers[?(@.id == " + micro + ")].practice").value(contains(true)))
				.andExpect(jsonPath("$.tiers[?(@.id == " + micro + ")].usableMib").value(contains(1664)))
				.andExpect(jsonPath("$.tiers[?(@.id == " + micro + ")].computeMode").value(empty()))
				.andExpect(jsonPath("$.tiers[?(@.id == " + micro + ")].gpus").value(empty()));
		// 수강생에게는 실습 티어만 반환하고, 빈 자리가 있는 첫 실습 티어가 미리 선택된다
		call(student, get(TIERS))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.defaultTierId").value(micro))
				.andExpect(jsonPath("$.tiers[*].id").value(hasItem(micro)))
				.andExpect(jsonPath("$.tiers[*].id").value(not(hasItem(small))))
				.andExpect(jsonPath("$.tiers[*].practice").value(not(hasItem(false))));
		call(student, get(ADMIN_TIERS)).andExpect(status().isForbidden());

		// 장비의 동시 인스턴스 상한이 자리 수보다 적으면 상한만큼만 표시된다
		call(admin, patch(NODES + "/{id}", nodeId), "{\"maxInstances\": 1}").andExpect(status().isOk());
		expectSeats(researcher, micro, 1, 1);
		call(admin, patch(NODES + "/{id}", nodeId), "{\"maxInstances\": 5}").andExpect(status().isOk());

		// 보고가 끊기면 0이 되고, 재개되면 다시 표시된다. 비우는 중에도 0이다
		setHeartbeatSecondsAgo(nodeId, 60);
		expectSeats(researcher, micro, 0, 0);
		setHeartbeatSecondsAgo(nodeId, 0);
		expectSeats(researcher, micro, 2, 2);
		call(admin, post(NODES + "/{id}/drain", nodeId)).andExpect(status().isOk());
		expectSeats(researcher, micro, 0, 0);
		expectSeats(researcher, small, 0, 0);
	}

	@Test
	@DisplayName("카드 나누기는 장비 행을 잠근다. 장비를 잠근 다른 트랜잭션(재측정 접수 등)이 끝날 때까지 기다린다")
	void assignWaitsForNodeLock() throws Exception {
		insertUser("planadmin9", "ADMIN", "ACTIVE", false);
		String admin = accessToken(login("planadmin9", PASSWORD));
		int nodeId = insertNode("lock-node", "READY", null, 5);
		int gpuId = insertGpu(nodeId, insertGpuModel("시험 2060 SUPER (lock)", 8191, 160, 64), 0, 7784);
		int micro = createTier(admin, "lock.micro", 1664);

		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			// 다른 트랜잭션이 장비 행을 잠그고 있다
			Future<?> holder = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
				jdbcTemplate.queryForObject("SELECT id FROM node WHERE id = ? FOR UPDATE", Integer.class, nodeId);
				locked.countDown();
				try {
					release.await(10, TimeUnit.SECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			}));
			assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
			Future<Integer> assigning = pool.submit(
					() -> assign(admin, gpuId, entry(micro, 1)).andReturn().getResponse().getStatus());

			// 잠금이 풀리기 전에는 끝나지 않고, 풀리면 저장된다
			assertThatThrownBy(() -> assigning.get(700, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
			release.countDown();
			assertThat(assigning.get(5, TimeUnit.SECONDS)).isEqualTo(200);
			holder.get(5, TimeUnit.SECONDS);
		} finally {
			release.countDown();
			pool.shutdownNow();
		}
	}

	private void expectSeats(String token, int tierId, int total, int available) throws Exception {
		call(token, get(TIERS))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.tiers[?(@.id == " + tierId + ")].totalSlots").value(contains(total)))
				.andExpect(jsonPath("$.tiers[?(@.id == " + tierId + ")].availableSlots").value(contains(available)));
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request) throws Exception {
		return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
	}

	private ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
		return call(token, request.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	/** entries의 자리 구성대로 카드를 나눈다. entries가 없으면 빈 배열을 보낸다. */
	private ResultActions assign(String token, int gpuId, String... entries) throws Exception {
		return call(token, put(ADMIN_GPUS + "/{id}/tiers", gpuId), "{\"tiers\": [" + String.join(", ", entries) + "]}");
	}

	private static String entry(int tierId, int slots) {
		return "{\"tierId\": %d, \"slots\": %d}".formatted(tierId, slots);
	}

	/** 실습용이 아닌 티어를 API로 만들고 id를 반환한다. */
	private int createTier(String token, String name, int usableMib) throws Exception {
		return idOf(call(token, post(ADMIN_TIERS),
				"{\"name\": \"%s\", \"usableMib\": %d, \"diskQuotaGb\": 100}".formatted(name, usableMib))
				.andExpect(status().isCreated()));
	}

	private static int idOf(ResultActions created) throws Exception {
		return JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.id");
	}

	/** 카드에 저장된 자리(티어 id → 자리 수) */
	private Map<Integer, Integer> slotsOn(int gpuId) {
		List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT tier_id, slots FROM gpu_tier WHERE gpu_id = ?",
				gpuId);
		return rows.stream().collect(Collectors.toMap(row -> ((Number) row.get("tier_id")).intValue(),
				row -> (Integer) row.get("slots")));
	}
}
