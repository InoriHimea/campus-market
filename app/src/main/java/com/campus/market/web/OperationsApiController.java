package com.campus.market.web;

import com.campus.market.service.DatabaseAnalyticsRecorder;
import com.campus.market.service.OperationsService;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class OperationsApiController {
    private final DatabaseAnalyticsRecorder analytics;
    private final OperationsService operations;
    public OperationsApiController(DatabaseAnalyticsRecorder analytics, OperationsService operations) {
        this.analytics = analytics;
        this.operations = operations;
    }

    @PostMapping("/api/analytics/events")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void record(@RequestBody JsonNode body) {
        if (body == null || !body.isObject() || body.size() != 2 || !body.has("event") || !body.get("event").isTextual()
                || !body.has("itemId") || !body.get("itemId").isIntegralNumber() || !body.get("itemId").canConvertToLong())
            throw new IllegalArgumentException("只接受 event 和整数 itemId");
        analytics.recordClient(body.get("event").textValue(), body.get("itemId").longValue());
    }

    @GetMapping("/api/admin/operations")
    public OperationsService.Report report(@RequestParam(required = false) Long itemId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        return operations.report(itemId, from, to);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> invalid() {
        return ResponseEntity.badRequest().body(Map.of("message", "埋点或统计筛选参数不合法"));
    }
}
