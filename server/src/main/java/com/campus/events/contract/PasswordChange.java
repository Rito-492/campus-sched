package com.campus.events.contract;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 本人修改密码：需校验当前密码；新密码规则与新建账号一致（≥8 字符、UTF-8 ≤72 字节）。 */
public record PasswordChange(
        @NotBlank @Size(max = 72) String currentPassword,
        @NotBlank @Size(min = 8, max = 72) String newPassword) {}
