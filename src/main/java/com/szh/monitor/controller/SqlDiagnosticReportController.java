package com.szh.monitor.controller;

import com.szh.monitor.form.SqlDiagnosticReport;
import com.szh.monitor.service.impl.SqlDiagnosticReportService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SqlDiagnosticReportController {
    private final SqlDiagnosticReportService service;

    public SqlDiagnosticReportController(SqlDiagnosticReportService service) {
        this.service = service;
    }

    @GetMapping("/api/sql-diagnostics/{token}")
    public ResponseEntity<SqlDiagnosticReport> report(@PathVariable String token) {
        SqlDiagnosticReport report = service.find(token);
        ResponseEntity.BodyBuilder response = report == null ? ResponseEntity.status(404) : ResponseEntity.ok();
        return response.cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .header("X-Robots-Tag", "noindex, nofollow")
                .body(report);
    }
}
