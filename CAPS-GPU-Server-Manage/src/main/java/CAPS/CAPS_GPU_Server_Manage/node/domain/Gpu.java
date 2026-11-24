package CAPS.CAPS_GPU_Server_Manage.node.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 그래픽카드(장치). 나눠 줄 수 있는 양(풀)은 장비가 아니라 카드 단위로 관리한다.
 * 카드를 어떻게 나눴는지는 tier 도메인의 GpuTier에 있다. 행은 측정 보고가 만든다(RunnerReportService.reportCalibration, 아직 구현하지 않았다).
 */
@Entity
@Table(name = "gpu")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Gpu {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "node_id", nullable = false)
	private Node node;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "gpu_model_id", nullable = false)
	private GpuModel model;

	/** 장비의 GPU 번호. 한 장비 안에서 중복되지 않는다 */
	@Column(name = "device_index", nullable = false)
	private int deviceIndex;

	/** NVML GPU UUID. 재부팅으로 번호가 바뀌어도 같은 장치임을 알 수 있다 */
	@Column(length = 60)
	private String uuid;

	/** 풀. 유휴 상태에서 비어 있다고 측정된 양이고, 나눠 줄 수 있는 총량이다 */
	@Column(name = "pool_mib", nullable = false)
	private int poolMib;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
	}
}
