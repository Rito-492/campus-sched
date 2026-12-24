package com.campus.events.foundation;

import com.campus.events.contract.CommandResult;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

public final class Responses {
    private static final MediaType JSON_UTF8 = new MediaType("application", "json", StandardCharsets.UTF_8);
    private Responses() {}
    public static CommandResult success(int status, Object data) {
        return new CommandResult(status, Map.of("data", data, "requestId", RequestIds.current()));
    }
    public static CommandResult error(int status, String code, String message, Object details) {
        return new CommandResult(status, Map.of("error", Map.of("code", code, "message", message,
                "details", details == null ? Map.of() : details), "requestId", RequestIds.current()));
    }
    public static CommandResult list(List<?> items, boolean truncated) {
        return new CommandResult(200, Map.of("data", items, "truncated", truncated, "requestId", RequestIds.current()));
    }
    public static ResponseEntity<Object> http(CommandResult result) {
        // 显式声明 UTF-8：部分客户端（如 Windows PowerShell 5.1）在缺少 charset 时按本地编码解析，中文会显示成乱码。
        return ResponseEntity.status(result.httpStatus()).contentType(JSON_UTF8).body(result.body());
    }
}
