package CAPS.CAPS_GPU_Server_Manage.setting.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import CAPS.CAPS_GPU_Server_Manage.setting.domain.AppSetting;

public interface AppSettingRepository extends JpaRepository<AppSetting, String> {
}
