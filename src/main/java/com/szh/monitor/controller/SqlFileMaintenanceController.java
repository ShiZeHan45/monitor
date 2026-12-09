package com.szh.monitor.controller;

import com.szh.monitor.annotation.OperationLog;
import com.szh.monitor.form.SqlFileEditor;
import com.szh.monitor.service.impl.SqlFileMaintenance;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/sql-files")
public class SqlFileMaintenanceController {
    private final SqlFileMaintenance files;

    public SqlFileMaintenanceController(SqlFileMaintenance files) {
        this.files = files;
    }

    @GetMapping("/catalog")
    public List<SqlFileMaintenance.Entry> catalog(@RequestParam(required = false) String role) throws IOException {
        return files.catalog().stream().filter(entry -> role == null || role.equals(entry.getRole()))
                .collect(Collectors.toList());
    }

    @PutMapping("/{filename}/edit")
    @OperationLog(module = "SQL文件", operationType = "EDIT", description = "编辑SQL文件与预警配置")
    public ResponseEntity<Map<String, Object>> save(@PathVariable String filename, @RequestBody SqlFileEditor request) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", false);
        try {
            files.edit(filename, request);
            result.put("success", true);
            result.put("message", "保存成功");
            return ResponseEntity.ok(result);
        } catch (NoSuchFileException e) {
            result.put("message", "SQL 文件不存在，请刷新列表");
            return ResponseEntity.status(404).body(result);
        } catch (IllegalArgumentException e) {
            result.put("message", e.getMessage());
            return ResponseEntity.badRequest().body(result);
        } catch (IOException e) {
            result.put("message", "SQL 文件写入失败，请检查目录权限或文件状态");
            return ResponseEntity.internalServerError().body(result);
        }
    }
}
