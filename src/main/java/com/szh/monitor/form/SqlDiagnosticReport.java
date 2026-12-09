package com.szh.monitor.form;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SqlDiagnosticReport {
    private String environmentName;
    private List<Script> scripts;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Script {
        private String fileName;
        private String content;
    }
}
