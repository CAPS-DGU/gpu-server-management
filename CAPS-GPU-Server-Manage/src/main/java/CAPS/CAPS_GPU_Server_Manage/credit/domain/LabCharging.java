package CAPS.CAPS_GPU_Server_Manage.credit.domain;

import CAPS.CAPS_GPU_Server_Manage.credit.domain.CreditMath.Charging;

/** 연구실이 내는 과금 중인 인스턴스 하나와 그 소유자 */
public record LabCharging(Long userId, Charging charging) {
}
