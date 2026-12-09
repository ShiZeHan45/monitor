package com.szh.monitor.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.szh.monitor.form.SqlDiagnosticReport;
import com.szh.monitor.mapper.SqlDiagnosticReportMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Service
public class SqlDiagnosticReportService {
    private static final long RETENTION_MS = Duration.ofDays(14).toMillis();
    private final SqlDiagnosticFiles files;
    private final SqlDiagnosticReportMapper mapper;
    private final ObjectMapper json;
    private final String baseUrl;

    public SqlDiagnosticReportService(SqlDiagnosticFiles files, SqlDiagnosticReportMapper mapper, ObjectMapper json,
            @Value("${watcher.sql.diagnostic-base-url:http://192.168.199.85}") String baseUrl) {
        this.files = files;
        this.mapper = mapper;
        this.json = json;
        this.baseUrl = baseUrl.replaceFirst("/+$", "");
    }

    public String publish(String environment, List<String> selected) {
        List<SqlDiagnosticReport.Script> scripts = files.snapshot(selected);
        if (scripts.isEmpty()) return null;
        String token = UUID.randomUUID().toString();
        try {
            mapper.insert(token, System.currentTimeMillis() + RETENTION_MS,
                    json.writeValueAsString(new SqlDiagnosticReport(environment, scripts)));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法保存排查脚本快照", e);
        }
        return baseUrl + "/sql-diagnostics.html?id=" + token;
    }

    public SqlDiagnosticReport find(String token) {
        if (!token.matches("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")) return null;
        String payload = mapper.findActive(token, System.currentTimeMillis());
        if (payload == null) return null;
        try {
            return json.readValue(payload, SqlDiagnosticReport.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法读取排查脚本快照", e);
        }
    }

    @Scheduled(cron = "0 20 3 * * *")
    public void clearExpired() {
        mapper.deleteExpired(System.currentTimeMillis());
    }
}
