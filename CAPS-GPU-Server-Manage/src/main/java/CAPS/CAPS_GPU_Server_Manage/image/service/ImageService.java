package CAPS.CAPS_GPU_Server_Manage.image.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import CAPS.CAPS_GPU_Server_Manage.global.error.ApiException;
import CAPS.CAPS_GPU_Server_Manage.global.error.ErrorCode;
import CAPS.CAPS_GPU_Server_Manage.image.domain.Image;
import CAPS.CAPS_GPU_Server_Manage.image.dto.CreateImageRequest;
import CAPS.CAPS_GPU_Server_Manage.image.dto.ImageResponse;
import CAPS.CAPS_GPU_Server_Manage.image.dto.ImageSummary;
import CAPS.CAPS_GPU_Server_Manage.image.dto.UpdateImageRequest;
import CAPS.CAPS_GPU_Server_Manage.image.repository.ImageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 이미지: 사용자용 목록, 관리자용 기능(목록, 추가, 수정). 삭제는 없다(비활성화한다).
 * 이미지가 하나라도 있으면 기본 이미지는 항상 하나이고 활성화되어 있다. 비활성화하거나 기본 지정을 해제할 수 없고, 다른 이미지를 기본으로 지정하면 바뀐다.
 * 이미지를 선택하지 않고 만든 인스턴스가 사용할 이미지가 항상 있게 하기 위해서다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImageService {

	private final ImageRepository imageRepository;

	/** 생성 화면에 표시할 이미지. 활성화된 이미지만 포함하고, 기본 이미지가 맨 앞에 나온다. */
	@Transactional(readOnly = true)
	public List<ImageSummary> listEnabled() {
		return imageRepository.findAllInListOrder(true).stream().map(ImageSummary::from).toList();
	}

	/** 인스턴스를 만들 때 선택한 이미지를 조회한다. 활성화 여부는 호출하는 쪽에서 확인한다. */
	@Transactional(readOnly = true)
	public Optional<Image> findById(Long imageId) {
		return imageRepository.findById(imageId);
	}

	/** 이미지를 선택하지 않고 만든 인스턴스가 사용할 기본 이미지. 이미지가 하나도 없으면 비어 있다. */
	@Transactional(readOnly = true)
	public Optional<Image> findDefault() {
		return imageRepository.findByDefaultImageTrue();
	}

	/** 관리자용 목록. 비활성화된 이미지도 포함한다. */
	@Transactional(readOnly = true)
	public List<ImageResponse> listAll() {
		Map<Long, Long> activeInstances = imageRepository.countActiveInstancesByImage();
		return imageRepository.findAllInListOrder(false).stream()
				.map(image -> ImageResponse.of(image, activeInstances.getOrDefault(image.getId(), 0L)))
				.toList();
	}

	/** 이미지를 추가한다. 이미지가 하나도 없을 때 만든 첫 이미지는 기본 이미지가 된다. */
	@Transactional
	public ImageResponse create(Long adminId, CreateImageRequest request) {
		// 추가와 수정을 하나씩 순서대로 처리한다. 기본 이미지를 동시에 바꿔도 둘이 되거나 없어지지 않는다
		imageRepository.lockForChange();
		boolean first = imageRepository.count() == 0;
		boolean makeDefault = first || Boolean.TRUE.equals(request.isDefault());
		boolean enabled = request.enabled() == null || request.enabled();
		if (makeDefault && !enabled) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED,
					Boolean.TRUE.equals(request.isDefault()) ? "비활성화된 이미지는 기본으로 지정할 수 없습니다."
							: "첫 이미지는 기본 이미지가 되므로 비활성화된 상태로 만들 수 없습니다.");
		}
		if (makeDefault) {
			// 먼저 해제하고 그다음에 지정한다. 순서가 바뀌면 기본 이미지가 잠깐 둘이 되어 유니크 인덱스를 위반한다
			imageRepository.clearDefault();
		}
		Image created = Image.of(request.name().strip(), request.kind(), request.reference(),
				blankToNull(request.libraries()), request.builtAt(), makeDefault, enabled);
		created.describe(blankToNull(request.osFamily()) == null ? "UBUNTU" : request.osFamily(),
				blankToNull(request.osName()) == null ? "Ubuntu 24.04" : request.osName().strip(),
				request.packages() == null || request.packages());
		if (request.calibrationImageId() != null) {
			created.calibrateAs(calibrationImageOf(request.calibrationImageId(), null));
		}
		Image image = imageRepository.save(created);
		log.info("이미지 추가 imageId={} default={} enabled={} adminId={}", image.getId(), makeDefault, enabled, adminId);
		// 방금 만든 이미지를 사용 중인 인스턴스는 없다
		return ImageResponse.of(image, 0);
	}

	/** 보낸 필드만 바꾼다. isDefault를 true로 보내면 현재 기본 이미지의 지정은 해제된다. */
	@Transactional
	public ImageResponse update(Long adminId, Long imageId, UpdateImageRequest request) {
		imageRepository.lockForChange();
		Image image = imageRepository.findById(imageId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "이미지를 찾을 수 없습니다."));
		boolean raise = Boolean.TRUE.equals(request.getIsDefault()) && !image.isDefaultImage();
		boolean enabled = request.getEnabled() != null ? request.getEnabled() : image.isEnabled();
		if (image.isDefaultImage() && Boolean.FALSE.equals(request.getIsDefault())) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED,
					"기본 이미지 지정은 직접 해제할 수 없습니다. 다른 이미지를 기본으로 지정하면 자동으로 해제됩니다.");
		}
		if (image.isDefaultImage() && !enabled) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED,
					"기본 이미지는 비활성화할 수 없습니다. 다른 이미지를 기본으로 지정한 뒤에 비활성화해 주세요.");
		}
		if (raise && !enabled) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "비활성화된 이미지는 기본으로 지정할 수 없습니다.");
		}

		// 실제로 달라진 필드만 수정하고, 무엇이 바뀌었는지 로그에 남긴다
		List<String> changed = new ArrayList<>();
		String name = request.getName() == null ? null : request.getName().strip();
		if (name != null && !name.equals(image.getName())) {
			image.rename(name);
			changed.add("name");
		}
		if (request.getKind() != null && request.getKind() != image.getKind()) {
			image.changeKind(request.getKind());
			changed.add("kind");
		}
		if (request.getReference() != null && !request.getReference().equals(image.getReference())) {
			image.changeReference(request.getReference());
			changed.add("reference");
		}
		if (request.changesLibraries() && !Objects.equals(blankToNull(request.getLibraries()), image.getLibraries())) {
			image.changeLibraries(blankToNull(request.getLibraries()));
			changed.add("libraries");
		}
		if (request.changesBuiltAt() && !Objects.equals(request.getBuiltAt(), image.getBuiltAt())) {
			image.changeBuiltAt(request.getBuiltAt());
			changed.add("builtAt");
		}
		if (enabled != image.isEnabled()) {
			image.changeEnabled(enabled);
			changed.add("enabled");
		}
		String osFamily = request.getOsFamily() == null ? image.getOsFamily() : request.getOsFamily();
		String osName = request.getOsName() == null ? image.getOsName() : request.getOsName().strip();
		boolean packages = request.getPackages() == null ? image.isWithPackages() : request.getPackages();
		if (!osFamily.equals(image.getOsFamily()) || !osName.equals(image.getOsName()) || packages != image.isWithPackages()) {
			image.describe(osFamily, osName, packages);
			changed.add("os");
		}
		if (request.getCalibrationImageId() != null) {
			Image calibration = request.getCalibrationImageId() == 0 ? null
					: calibrationImageOf(request.getCalibrationImageId(), imageId);
			if (!Objects.equals(calibration == null ? null : calibration.getId(),
					image.getCalibrationImage() == null ? null : image.getCalibrationImage().getId())) {
				image.calibrateAs(calibration);
				changed.add("calibrationImage");
			}
		}
		if (raise) {
			// 엔티티 둘을 수정만 해 두면 DB에 반영되는 순서가 정해지지 않는다. 일괄 수정으로 먼저 해제하고 그다음에 지정한다
			imageRepository.clearDefault();
			image.markDefault();
			changed.add("default");
		}
		if (!changed.isEmpty()) {
			log.info("이미지 수정 imageId={} changed={} default={} enabled={} adminId={}", imageId, changed,
					image.isDefaultImage(), image.isEnabled(), adminId);
		}
		return ImageResponse.of(image, imageRepository.countActiveInstancesByImage().getOrDefault(imageId, 0L));
	}

	/** 앞뒤 공백을 제거하고, 남는 문자가 없으면 비운 것으로 본다. */
	/** 보정 결과를 대신 쓸 이미지. 그 이미지는 자기 보정 결과를 쓰고 기본 패키지가 있는 이미지여야 한다(한 단계만 허용한다). */
	private Image calibrationImageOf(Long calibrationImageId, Long selfId) {
		if (calibrationImageId.equals(selfId)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "자기 자신을 보정 이미지로 지정할 수 없습니다.");
		}
		Image calibration = imageRepository.findById(calibrationImageId)
				.orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "보정 이미지를 찾을 수 없습니다."));
		if (calibration.getCalibrationImage() != null) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "다른 이미지의 보정 결과를 쓰는 이미지는 보정 이미지로 지정할 수 없습니다.");
		}
		if (!calibration.isWithPackages()) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "기본 패키지가 없는 이미지는 보정할 수 없어 보정 이미지로 지정할 수 없습니다.");
		}
		return calibration;
	}

	private static String blankToNull(String text) {
		return text == null || text.isBlank() ? null : text.strip();
	}
}
