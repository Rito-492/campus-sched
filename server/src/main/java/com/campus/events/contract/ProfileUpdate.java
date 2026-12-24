package com.campus.events.contract;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 本人修改显示名：只允许修改 displayName，用户名与身份不可自助变更。 */
public record ProfileUpdate(@NotBlank @Size(min = 1, max = 50) String displayName) {}
