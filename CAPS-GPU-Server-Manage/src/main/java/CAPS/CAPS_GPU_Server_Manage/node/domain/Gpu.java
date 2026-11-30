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
 * 카드를 쓰고 있는 인스턴스는 instance의 gpu(첫 카드)와 instance_gpu(나머지 카드)에 있다. 행은 측정 보고가 만든다(RunnerReportService.reportCalibration).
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

	/** 지금 배치에 쓸 수 없는 이유. Runner가 하트비트로 알린다. null이면 쓸 수 있다 */
	@Column(name = "unavailable_reason", length = 30)
	private String unavailableReason;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** 측정 보고가 처음 본 카드 */
	public static Gpu of(Node node, GpuModel model, int deviceIndex, String uuid, int poolMib) {
		Gpu gpu = new Gpu();
		gpu.node = node;
		gpu.model = model;
		gpu.deviceIndex = deviceIndex;
		gpu.uuid = uuid;
		gpu.poolMib = poolMib;
		return gpu;
	}

	/** 다시 측정한 값으로 바꾼다. 카드에 지정한 자리는 그대로다 */
	public void recalibrate(GpuModel model, String uuid, int poolMib) {
		this.model = model;
		if (uuid != null) {
			this.uuid = uuid;
		}
		this.poolMib = poolMib;
	}

	/** Runner가 알린 카드 상태. reason이 null이면 쓸 수 있는 카드다 */
	public void markUnavailable(String reason) {
		this.unavailableReason = reason;
	}

	public boolean isAvailable() {
		return unavailableReason == null;
	}

	@PrePersist
	void onCreate() {
		createdAt = Instant.now();
	}
}
