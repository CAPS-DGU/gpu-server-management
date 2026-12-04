package CAPS.CAPS_GPU_Server_Manage.instance.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.instance.domain.InstanceSetting;

/** 인스턴스 설정. 키는 접속 이름이다 */
public interface InstanceSettingRepository extends JpaRepository<InstanceSetting, String> {
}
