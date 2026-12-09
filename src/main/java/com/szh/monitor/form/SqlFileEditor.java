package com.szh.monitor.form;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class SqlFileEditor {
    private String content;
    private String role;
    private String notifyUsers = "";
    private List<Long> recipientIds = new ArrayList<>();
    private List<String> diagnosticFiles = new ArrayList<>();
}
